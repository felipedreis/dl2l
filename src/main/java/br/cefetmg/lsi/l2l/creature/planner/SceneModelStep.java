package br.cefetmg.lsi.l2l.creature.planner;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.translate.TranslateException;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.ml.PlannerModules;

import java.util.List;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.GEOMETRY_OUTPUTS;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.MAX_SLOTS;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.VISION_RANGE;

/**
 * One step of the scene model for a batch of expansions: builds the inputs ({@link ModelBatch}), runs the model once, and turns
 * each row's outputs into the child scene, valued by V(K|H) of the predicted drive change. The whole scene is predicted and fed
 * back: every object still present moves, may come into or out of contact and may disappear; the creature's own entry stays.
 *
 * <p>A plan sends a different batch size at every depth, and libtorch's JIT graph optimizer re-optimises for each new size; that
 * is why the simulation runs with {@code -Dai.djl.pytorch.graph_optimizer=false} (scripts/run-dl2l.sh).
 */
final class SceneModelStep implements AutoCloseable {

    /** Floor of the length of a predicted (sine, cosine) before it is renormalised, so a prediction near (0, 0) stays finite. */
    private static final double MIN_BEARING_NORM = 1e-6;

    private final Predictor<NDList, NDList> predictor;
    /** Null unless the model is split (v6). */
    private final HistoryEncoder historyEncoder;
    private final boolean windowed;
    private final HomeostaticValue value;
    private final PlanCost cost;

    SceneModelStep(PlannerModules modules, boolean windowed, HomeostaticValue value, PlanCost cost) {
        this.predictor = modules.rows().newPredictor();
        this.historyEncoder = modules.historyEncoder() == null ? null : new HistoryEncoder(modules.historyEncoder().newPredictor());
        this.windowed = windowed;
        this.value = value;
        this.cost = cost;
    }

    /** The histories of the nodes these expansions (one depth's) come from, for a split model; null otherwise. */
    EncodedHistories encodeHistories(List<Expansion> expansions) {
        if (historyEncoder == null) return null;
        long start = System.nanoTime();
        EncodedHistories encoded = historyEncoder.encode(expansions);
        cost.addEncoding(System.nanoTime() - start);
        return encoded;
    }

    /** Appends to {@code children} the predicted child of every expansion, in order; each step's value is weighted by {@code discountWeight}. */
    void predictChildren(List<Expansion> expansions, EncodedHistories encoded, double discountWeight, List<PlanNode> children) {
        long buildStart = System.nanoTime();
        ModelBatch batch = ModelBatch.of(expansions, expansions.get(0).node().scene().historyLength(), encoded);
        long modelStart = System.nanoTime();
        cost.addBuild(modelStart - buildStart);
        ModelOutputs outputs = run(batch);
        long applyStart = System.nanoTime();
        cost.addModelCall(applyStart - modelStart);
        for (int batchRow = 0; batchRow < batch.size; batchRow++) {
            children.add(childOf(expansions.get(batchRow), batchRow, batch.slotOrder[batchRow], outputs, discountWeight));
        }
        cost.addApply(System.nanoTime() - applyStart);
    }

    private ModelOutputs run(ModelBatch batch) {
        try (NDManager manager = NDManager.newBaseManager()) {
            return ModelOutputs.of(predictor.predict(batch.toTensors(manager, windowed)));
        } catch (TranslateException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** The scene after one expansion, as the model predicts it, with the value collected on the way. */
    private PlanNode childOf(Expansion expansion, int batchRow, int[] slotOrder, ModelOutputs outputs, double discountWeight) {
        PlanNode parent = expansion.node();
        SceneState before = parent.scene();
        SceneState after = before.copy();
        applyObjectChanges(before, after, batchRow, slotOrder, outputs);
        double[] driveChange = new double[DRIVES];
        for (int drive = 0; drive < DRIVES; drive++) {
            driveChange[drive] = outputs.driveChange()[batchRow * DRIVES + drive];
            after.driveLevels[drive] = before.driveLevels[drive] + driveChange[drive];
        }
        double cumulativeValue = parent.cumulativeValue() + discountWeight * value.value(driveChange, before.driveLevels);
        pushHistory(before, after, expansion.actionIndex(), batchRow, outputs);
        return new PlanNode(after, cumulativeValue, expansion.firstStepIndex(), parent, expansion.slot(), expansion.actionIndex());
    }

    /** Moves every object of the row's scene by its predicted change, renormalises its bearing, and sets contact and presence. */
    private static void applyObjectChanges(SceneState before, SceneState after, int batchRow, int[] slotOrder, ModelOutputs outputs) {
        float[] geometry = outputs.geometry();
        for (int position = 0; position < slotOrder.length; position++) {
            int slot = slotOrder[position];
            if (before.objects.isSelf(slot)) continue;
            int output = batchRow * MAX_SLOTS + position;
            int geometryOutput = output * GEOMETRY_OUTPUTS;
            after.distance[slot] = Math.max(0.0, before.distance[slot] + VISION_RANGE * geometry[geometryOutput]);
            double sine = before.sine[slot] + geometry[geometryOutput + 1];
            double cosine = before.cosine[slot] + geometry[geometryOutput + 2];
            double norm = Math.max(MIN_BEARING_NORM, Math.sqrt(sine * sine + cosine * cosine));
            after.sine[slot] = sine / norm;
            after.cosine[slot] = cosine / norm;
            after.contact[slot] = outputs.contactLogit()[output] > 0.0;   // sigmoid(logit) > 0.5
            after.present[slot] = before.present[slot] && outputs.presenceLogit()[output] > 0.0;
        }
    }

    /** The history one cycle later: the act just taken and its predicted drive change become the newest entry. */
    private static void pushHistory(SceneState before, SceneState after, int actionIndex, int batchRow, ModelOutputs outputs) {
        int historyLength = before.historyLength();
        System.arraycopy(before.pastActions, 0, after.pastActions, 1, historyLength - 1);
        after.pastActions[0] = actionIndex;
        System.arraycopy(before.pastDriveChanges, 0, after.pastDriveChanges, DRIVES, (historyLength - 1) * DRIVES);
        for (int drive = 0; drive < DRIVES; drive++) after.pastDriveChanges[drive] = outputs.driveChange()[batchRow * DRIVES + drive];
    }

    @Override
    public void close() {
        if (historyEncoder != null) historyEncoder.close();
        try {
            predictor.close();
        } catch (Exception ignored) {
            // closing a predictor that failed is not worth reporting: the planner is being discarded
        }
    }
}
