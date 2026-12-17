package br.cefetmg.lsi.l2l.creature.ml;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import br.cefetmg.lsi.l2l.creature.bd.ScenePredictionState;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Scene world models in shadow mode (docs/plans/a6-scene-model-in-creature.md; the Python model is ml/scene/model.py). Per
 * decision cycle, for every candidate (action, target) of the scene, each configured model predicts the target's next state and
 * the change of the four drives; the rows go to {@code scene_predictions}. The arbiter's choice is never touched, and any failure
 * here only switches the shadow off. One instance per creature, used on the creature's thread.
 *
 * <p>Inputs follow ml/scene/data.py exactly: up to 12 slots, the target first and the others in candidate-set order; the
 * creature's own record supplies the history (v3: previous act and last change of the drives; v4: the last 24 cycles).
 */
public class SceneShadow implements AutoCloseable {

    private static final Logger logger = Logger.getLogger(SceneShadow.class.getName());

    static final String[] TYPES = {"RED_APPLE", "GREEN_APPLE", "GRAY_APPLE", "CACTUS", "ALOE", "self"};
    static final ActionType[] ACTIONS = {ActionType.APPROACH, ActionType.AVOID, ActionType.EAT, ActionType.ESCAPE,
            ActionType.OBSERVE, ActionType.SLEEP, ActionType.WANDER};
    static final int S = 12, FEAT = 11, N_DRV = 4, WINDOW = 24;
    static final double VISION = 150.0, H_SCALE = 3.5; // H_SCALE is applied inside the model; h goes in raw
    private static final int RING = 64;

    private final long creatureKey;
    private final Map<String, Predictor<NDList, NDList>> predictors = new LinkedHashMap<>();
    private final SceneHistory history = new SceneHistory();
    private boolean failed = false;

    public SceneShadow(SceneModelExtension.Impl ext, long creatureKey, List<String> modelNames) {
        this.creatureKey = creatureKey;
        for (String n : modelNames) {
            if (!n.equals("v3") && !n.equals("v4")) throw new IllegalArgumentException("unknown scene model: " + n);
            predictors.put(n, ext.model(n).newPredictor());
        }
    }

    /** One slot of the scene: type index, distance, sin, cos, contact. */
    record Slot(int type, double dist, double sin, double cos, boolean contact) {
        static Slot of(Perception p) {
            WorldObjectType t = p.objectType.getOrElse(null);
            if (t == null) return null;
            int ti = Arrays.asList(TYPES).indexOf(t.name());
            if (ti < 0) return null;
            if (t instanceof Self) return new Slot(ti, 0.0, 0.0, 0.0, false);
            return new Slot(ti, p.distance, Math.sin(p.angle), Math.cos(p.angle), p.distance <= FullAppraisal.contactDistance(t));
        }
    }

    /** The slots of a candidate set as the training data has them (ml/scene/data.py): one per object, the first of any duplicates (the logged
     *  candidate sets can hold an object twice, e.g. by touch and by sight); {@code slotOfRank[r]} is the slot of candidate r (-1: unknown type). */
    record SceneSlots(List<Slot> slots, List<Integer> rankOf, int[] slotOfRank) {}

    static SceneSlots slotsOf(List<Perception> candidates) {
        List<Slot> slots = new ArrayList<>();
        List<Integer> rankOf = new ArrayList<>();
        int[] slotOfRank = new int[candidates.size()];
        Map<SequentialId, Integer> seen = new java.util.HashMap<>();
        for (int r = 0; r < candidates.size(); r++) {
            Perception p = candidates.get(r);
            slotOfRank[r] = -1;
            Slot s = Slot.of(p);
            if (s == null) continue;
            Integer prior = p.id != null ? seen.get(p.id) : null;
            if (prior != null) { slotOfRank[r] = prior; continue; }
            slotOfRank[r] = slots.size();
            if (p.id != null) seen.put(p.id, slots.size());
            slots.add(s);
            rankOf.add(r);
        }
        return new SceneSlots(slots, rankOf, slotOfRank);
    }

    /** The row of {@code featurise} (ml/scene/model.py) for one slot. */
    static void featurise(Slot s, float[] out, int off) {
        out[off + s.type] = 1f;
        out[off + 6] = (float) Math.min(1.0, Math.max(0.0, s.dist / VISION));
        out[off + 7] = (float) Math.min(2.0, Math.max(0.0, (s.dist - VISION) / 1000.0));
        out[off + 8] = (float) s.sin;
        out[off + 9] = (float) s.cos;
        out[off + 10] = s.contact ? 1f : 0f;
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
            return doPredict(cycle, candidates, levels, afforded);
        } catch (RuntimeException e) {
            failed = true;
            logger.log(Level.WARNING, "SceneShadow: switched off after an inference failure", e);
            return List.of();
        }
    }

    private List<ScenePredictionState> doPredict(long cycle, List<Perception> candidates, double[] levels,
                                                 Function<Perception, List<ActionType>> afforded) {
        SceneSlots sc = slotsOf(candidates);
        List<Slot> slots = sc.slots();
        List<int[]> pairs = new ArrayList<>(); // {slot index, action index, candidate rank}
        for (int r = 0; r < candidates.size(); r++) {
            if (sc.slotOfRank()[r] < 0) continue;
            for (ActionType a : afforded.apply(candidates.get(r))) {
                int ai = Arrays.asList(ACTIONS).indexOf(a);
                if (ai >= 0) pairs.add(new int[]{sc.slotOfRank()[r], ai, r});
            }
        }
        if (pairs.isEmpty()) return List.of();
        int B = pairs.size();
        float[] feat = new float[B * S * FEAT];
        float[] mask = new float[B * S], isT = new float[B * S], h = new float[B * N_DRV];
        long[] act = new long[B];
        for (int b = 0; b < B; b++) {
            int t = pairs.get(b)[0];
            List<Integer> order = new ArrayList<>();
            order.add(t);
            for (int i = 0; i < slots.size() && order.size() < S; i++) if (i != t) order.add(i);
            for (int k = 0; k < order.size(); k++) {
                featurise(slots.get(order.get(k)), feat, (b * S + k) * FEAT);
                mask[b * S + k] = 1f;
            }
            isT[b * S] = 1f;
            act[b] = pairs.get(b)[1];
            for (int d = 0; d < N_DRV; d++) h[b * N_DRV + d] = (float) levels[d];
        }
        List<ScenePredictionState> rows = new ArrayList<>();
        try (NDManager mgr = NDManager.newBaseManager()) {
            NDArray nFeat = mgr.create(feat, new Shape(B, S, FEAT)), nMask = mgr.create(mask, new Shape(B, S)),
                    nT = mgr.create(isT, new Shape(B, S)), nAct = mgr.create(act), nH = mgr.create(h, new Shape(B, N_DRV));
            for (Map.Entry<String, Predictor<NDList, NDList>> e : predictors.entrySet()) {
                boolean window = e.getKey().equals("v4");
                NDArray pa, pd;
                if (window) {
                    long[] a = new long[WINDOW];
                    float[] d = new float[WINDOW * N_DRV];
                    for (int l = 1; l <= WINDOW; l++) history.token(cycle, l, levels, a, l - 1, d, (l - 1) * N_DRV);
                    long[] aB = new long[B * WINDOW];
                    float[] dB = new float[B * WINDOW * N_DRV];
                    for (int b = 0; b < B; b++) {
                        System.arraycopy(a, 0, aB, b * WINDOW, WINDOW);
                        System.arraycopy(d, 0, dB, b * WINDOW * N_DRV, WINDOW * N_DRV);
                    }
                    pa = mgr.create(aB, new Shape(B, WINDOW));
                    pd = mgr.create(dB, new Shape(B, WINDOW, N_DRV));
                } else {
                    long[] a = new long[1];
                    float[] d = new float[N_DRV];
                    history.token(cycle, 1, levels, a, 0, d, 0);
                    long[] aB = new long[B];
                    float[] dB = new float[B * N_DRV];
                    for (int b = 0; b < B; b++) {
                        aB[b] = a[0];
                        System.arraycopy(d, 0, dB, b * N_DRV, N_DRV);
                    }
                    pa = mgr.create(aB, new Shape(B));
                    pd = mgr.create(dB, new Shape(B, N_DRV));
                }
                NDList out;
                try {
                    out = e.getValue().predict(new NDList(nFeat, nMask, nT, nAct, nH, pa, pd));
                } catch (ai.djl.translate.TranslateException ex) {
                    throw new IllegalStateException(ex);
                }
                float[] geo = out.get(0).toFloatArray(), con = out.get(1).toFloatArray(), pres = out.get(2).toFloatArray(), dh = out.get(3).toFloatArray();
                for (int b = 0; b < B; b++) {
                    int g = (b * S) * 3;
                    double[] v = {sigmoid(pres[b * S]), VISION * geo[g], geo[g + 1], geo[g + 2], sigmoid(con[b * S]),
                            dh[b * N_DRV], dh[b * N_DRV + 1], dh[b * N_DRV + 2], dh[b * N_DRV + 3]};
                    rows.add(new ScenePredictionState(creatureKey, cycle, e.getKey(), ACTIONS[pairs.get(b)[1]].name(), pairs.get(b)[2], v));
                }
            }
        }
        return rows;
    }

    /** The model outputs for already-built inputs, for the parity test: returns {geo, contact, present, dh} flattened. */
    float[][] run(String model, NDList inputs) throws ai.djl.translate.TranslateException {
        NDList out = predictors.get(model).predict(inputs);
        float[][] r = new float[4][];
        for (int i = 0; i < 4; i++) r[i] = out.get(i).toFloatArray();
        return r;
    }

    private static double sigmoid(double x) { return 1.0 / (1.0 + Math.exp(-x)); }

    @Override
    public void close() {
        predictors.values().forEach(p -> { try { p.close(); } catch (Exception ignored) { } });
    }
}
