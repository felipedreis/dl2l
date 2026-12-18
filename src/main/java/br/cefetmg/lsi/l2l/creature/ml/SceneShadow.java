package br.cefetmg.lsi.l2l.creature.ml;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import ai.djl.translate.TranslateException;
import br.cefetmg.lsi.l2l.creature.bd.ScenePredictionState;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.GEOMETRY_OUTPUTS;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.HISTORY_WINDOW;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.MAX_SLOTS;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.VISION_RANGE;

/**
 * Scene world models in shadow mode (docs/plans/a6-scene-model-in-creature.md; the Python model is ml/scene/model.py). Per
 * decision cycle, for every candidate (action, target) of the scene, each configured model predicts the target's next state and
 * the change of the four drives; the rows go to {@code scene_predictions}. The arbiter's choice is never touched, and any failure
 * here only switches the shadow off. One instance per creature, used on the creature's thread.
 *
 * <p>Inputs follow ml/scene/data.py exactly for v3/v4 ({@link SceneEncoding}) and ml/scene/data_objects.py for v5/v6
 * ({@link ObjectSceneEncoding}): up to 12 slots, the target first and the others in candidate-set order; the creature's own record
 * supplies the history (v3/v5: previous act and last change of the drives; v4/v6: the last 24 cycles).
 */
public class SceneShadow implements AutoCloseable {

    private static final Logger logger = Logger.getLogger(SceneShadow.class.getName());

    private final long creatureKey;
    private final Map<String, Predictor<NDList, NDList>> predictors = new LinkedHashMap<>();
    private final SceneHistory history = new SceneHistory();
    private boolean failed = false;

    /** One row of the shadow's batch: the slot acted on, the act's model index, and the candidate rank it came from. */
    private record Pair(int slot, int actionIndex, int candidateRank) { }

    public SceneShadow(SceneModelExtension.Impl extension, long creatureKey, List<String> modelNames) {
        this.creatureKey = creatureKey;
        for (String modelName : modelNames) {
            if (!SceneModels.isKnown(modelName)) throw new IllegalArgumentException("unknown scene model: " + modelName);
            predictors.put(modelName, extension.model(modelName).newPredictor());
        }
    }

    /** Records what the creature did this cycle and the drives it saw, after the predictions for the cycle are made. */
    public void record(long cycle, ActionType executed, double[] levels) {
        history.record(cycle, executed, levels);
    }

    /**
     * @param candidates the cycle's candidate set, in decision_percepts rank order
     * @param afforded   the actions the creature may take on a perception (FullAppraisal's affordance rules)
     * @param levels     the drives h in hunger, sleep, pain, tedium order
     */
    public List<ScenePredictionState> predict(long cycle, List<Perception> candidates, double[] levels,
                                              Function<Perception, List<ActionType>> afforded) {
        if (failed) return List.of();
        try {
            return predictAll(cycle, candidates, levels, afforded);
        } catch (RuntimeException exception) {
            failed = true;
            logger.log(Level.WARNING, "SceneShadow: switched off after an inference failure", exception);
            return List.of();
        }
    }

    private List<ScenePredictionState> predictAll(long cycle, List<Perception> candidates, double[] levels,
                                                  Function<Perception, List<ActionType>> afforded) {
        List<ScenePredictionState> rows = new ArrayList<>();
        try (NDManager manager = NDManager.newBaseManager()) {
            for (Map.Entry<String, Predictor<NDList, NDList>> model : predictors.entrySet()) {
                EncodedScene scene = EncodedScene.of(model.getKey(), candidates);
                List<Pair> pairs = pairsOf(scene, candidates, afforded);
                if (pairs.isEmpty()) continue;
                NDList outputs = predictWith(model.getValue(), inputsOf(manager, model.getKey(), scene, pairs, cycle, levels));
                addRows(rows, cycle, model.getKey(), pairs, outputs);
            }
        }
        return rows;
    }

    /**
     * The scene as one model reads it: each slot's feature row and the slot of each candidate (-1: left out). v3/v4 keep the first entry
     * of an object ({@link SceneEncoding}); v5/v6 merge its entries and add the sense flags ({@link ObjectSceneEncoding}).
     */
    private record EncodedScene(int featureCount, List<float[]> slotRows, int[] slotOfCandidate) {

        static EncodedScene of(String model, List<Perception> candidates) {
            int featureCount = SceneModels.features(model);
            List<float[]> slotRows = new ArrayList<>();
            if (SceneModels.hasObjectSlots(model)) {
                ObjectSceneEncoding.ObjectSlots objects = ObjectSceneEncoding.slotsOf(candidates);
                for (ObjectSceneEncoding.ObjectSlot object : objects.slots()) {
                    float[] row = new float[featureCount];
                    ObjectSceneEncoding.featurise(object, row, 0);
                    slotRows.add(row);
                }
                return new EncodedScene(featureCount, slotRows, objects.slotOfCandidate());
            }
            SceneEncoding.SceneSlots slots = SceneEncoding.slotsOf(candidates);
            for (SceneEncoding.Slot slot : slots.slots()) {
                float[] row = new float[featureCount];
                SceneEncoding.featurise(slot, row, 0);
                slotRows.add(row);
            }
            return new EncodedScene(featureCount, slotRows, slots.slotOfCandidate());
        }
    }

    /** The model's seven inputs for the pairs: per row the scene with the pair's slot first, the act, the drives and the history. */
    private NDList inputsOf(NDManager manager, String model, EncodedScene scene, List<Pair> pairs, long cycle, double[] levels) {
        int batchSize = pairs.size();
        int featureCount = scene.featureCount();
        float[] features = new float[batchSize * MAX_SLOTS * featureCount];
        float[] mask = new float[batchSize * MAX_SLOTS];
        float[] isTarget = new float[batchSize * MAX_SLOTS];
        float[] drives = new float[batchSize * DRIVES];
        long[] actions = new long[batchSize];
        for (int batchRow = 0; batchRow < batchSize; batchRow++) {
            writeSceneRow(scene, pairs.get(batchRow).slot(), batchRow, features, mask);
            isTarget[batchRow * MAX_SLOTS] = 1f;
            actions[batchRow] = pairs.get(batchRow).actionIndex();
            for (int drive = 0; drive < DRIVES; drive++) drives[batchRow * DRIVES + drive] = (float) levels[drive];
        }
        NDList historyArrays = historyInputs(manager, SceneModels.isWindowed(model), cycle, levels, batchSize);
        return new NDList(manager.create(features, new Shape(batchSize, MAX_SLOTS, featureCount)),
                manager.create(mask, new Shape(batchSize, MAX_SLOTS)), manager.create(isTarget, new Shape(batchSize, MAX_SLOTS)),
                manager.create(actions), manager.create(drives, new Shape(batchSize, DRIVES)), historyArrays.get(0), historyArrays.get(1));
    }

    /**
     * Every afforded (slot, act) of the scene, in candidate-rank order; each entry of an object acts on the object's slot, and the row is
     * logged with that entry's rank.
     */
    private static List<Pair> pairsOf(EncodedScene scene, List<Perception> candidates,
                                      Function<Perception, List<ActionType>> afforded) {
        List<Pair> pairs = new ArrayList<>();
        for (int rank = 0; rank < candidates.size(); rank++) {
            int slot = scene.slotOfCandidate()[rank];
            if (slot < 0) continue;
            for (ActionType action : afforded.apply(candidates.get(rank))) {
                int actionIndex = SceneEncoding.actionIndex(action);
                if (actionIndex >= 0) pairs.add(new Pair(slot, actionIndex, rank));
            }
        }
        return pairs;
    }

    /** The scene of one batch row: the target slot first, then the others in order, up to the model's slot count. */
    private static void writeSceneRow(EncodedScene scene, int targetSlot, int batchRow, float[] features, float[] mask) {
        List<Integer> order = new ArrayList<>();
        order.add(targetSlot);
        for (int slot = 0; slot < scene.slotRows().size() && order.size() < MAX_SLOTS; slot++) if (slot != targetSlot) order.add(slot);
        int featureCount = scene.featureCount();
        for (int position = 0; position < order.size(); position++) {
            System.arraycopy(scene.slotRows().get(order.get(position)), 0, features, (batchRow * MAX_SLOTS + position) * featureCount,
                    featureCount);
            mask[batchRow * MAX_SLOTS + position] = 1f;
        }
    }

    /** The history inputs (previous acts, previous drive changes), the same for every row: a 24-cycle window for v4, one cycle for v3. */
    private NDList historyInputs(NDManager manager, boolean windowed, long cycle, double[] levels, int batchSize) {
        int lags = windowed ? HISTORY_WINDOW : 1;
        long[] pastActions = new long[lags];
        float[] pastDriveChanges = new float[lags * DRIVES];
        for (int lag = 1; lag <= lags; lag++) history.token(cycle, lag, levels, pastActions, lag - 1, pastDriveChanges, (lag - 1) * DRIVES);
        long[] actionBatch = new long[batchSize * lags];
        float[] driveBatch = new float[batchSize * lags * DRIVES];
        for (int batchRow = 0; batchRow < batchSize; batchRow++) {
            System.arraycopy(pastActions, 0, actionBatch, batchRow * lags, lags);
            System.arraycopy(pastDriveChanges, 0, driveBatch, batchRow * lags * DRIVES, lags * DRIVES);
        }
        if (windowed) {
            return new NDList(manager.create(actionBatch, new Shape(batchSize, HISTORY_WINDOW)),
                    manager.create(driveBatch, new Shape(batchSize, HISTORY_WINDOW, DRIVES)));
        }
        return new NDList(manager.create(actionBatch, new Shape(batchSize)), manager.create(driveBatch, new Shape(batchSize, DRIVES)));
    }

    private static NDList predictWith(Predictor<NDList, NDList> predictor, NDList inputs) {
        try {
            return predictor.predict(inputs);
        } catch (TranslateException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** One {@code scene_predictions} row per pair: the target's presence, geometry change and contact, and the drive change. */
    private void addRows(List<ScenePredictionState> rows, long cycle, String model, List<Pair> pairs, NDList outputs) {
        float[] geometry = outputs.get(0).toFloatArray();
        float[] contact = outputs.get(1).toFloatArray();
        float[] presence = outputs.get(2).toFloatArray();
        float[] driveChange = outputs.get(3).toFloatArray();
        for (int batchRow = 0; batchRow < pairs.size(); batchRow++) {
            int targetGeometry = (batchRow * MAX_SLOTS) * GEOMETRY_OUTPUTS;
            int targetSlot = batchRow * MAX_SLOTS;
            int drives = batchRow * DRIVES;
            double[] values = {sigmoid(presence[targetSlot]), VISION_RANGE * geometry[targetGeometry], geometry[targetGeometry + 1],
                    geometry[targetGeometry + 2], sigmoid(contact[targetSlot]),
                    driveChange[drives], driveChange[drives + 1], driveChange[drives + 2], driveChange[drives + 3]};
            Pair pair = pairs.get(batchRow);
            rows.add(new ScenePredictionState(creatureKey, cycle, model, SceneEncoding.ACTIONS.get(pair.actionIndex()).name(),
                    pair.candidateRank(), values));
        }
    }

    /** The model outputs for already-built inputs, for the parity test: returns {geometry, contact, present, drive change} flattened. */
    float[][] run(String model, NDList inputs) throws TranslateException {
        NDList outputs = predictors.get(model).predict(inputs);
        float[][] flattened = new float[4][];
        for (int output = 0; output < 4; output++) flattened[output] = outputs.get(output).toFloatArray();
        return flattened;
    }

    private static double sigmoid(double logit) { return 1.0 / (1.0 + Math.exp(-logit)); }

    @Override
    public void close() {
        predictors.values().forEach(predictor -> { try { predictor.close(); } catch (Exception ignored) { } });
    }
}
