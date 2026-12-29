package br.cefetmg.lsi.l2l.cluster.settings;

import java.util.List;

/**
 * The scene-model planner (docs/plans/a6-planner-in-creature.md). {@code model}: "v3", "v4", "v5", "v6" or "v7"; {@code depth}: cycles looked ahead;
 * {@code beam}: continuations kept for every first (act, target) at each depth; {@code discount}: per-cycle discount of the value
 * V(K|H) of the predicted drive change; the plan is kept and executed step by step while the correlation between the changes the model predicted since planning and the changes observed (whole scene and drives) stays above {@code correlation} (0 by default), and a new plan is made when it falls to it or below (a target that is gone or an act that is no longer allowed also forces one). Absent in {@link LearningSettings} (null) = the arbiter chooses as always.
 */
public record PlannerSettings(String model, int depth, int beam, double discount, double correlation) {

    /** The scene models the planner can use (v3/v4: first entry per object; v5/v6/v7: one slot per object with the sense flags). */
    public static final List<String> MODELS = List.of("v3", "v4", "v5", "v6", "v7");
    public static final int DEFAULT_DEPTH = 10;
    public static final int DEFAULT_BEAM = 2;
    public static final double DEFAULT_DISCOUNT = 0.95;
    public static final double DEFAULT_CORRELATION = 0.0;

    public PlannerSettings(String model, int depth, int beam, double discount) {
        this(model, depth, beam, discount, DEFAULT_CORRELATION);
    }

    public PlannerSettings {
        if (!MODELS.contains(model)) throw new IllegalArgumentException("plannerModel must be one of " + MODELS + ": " + model);
        if (depth < 1) throw new IllegalArgumentException("plannerDepth must be at least 1: " + depth);
        if (beam < 1) throw new IllegalArgumentException("plannerBeam must be at least 1: " + beam);
        if (!(correlation >= -1.0 && correlation < 1.0)) throw new IllegalArgumentException("plannerCorrelation must be in [-1, 1): " + correlation);
        if (!(discount > 0.0 && discount <= 1.0)) throw new IllegalArgumentException("plannerDiscount must be in (0, 1]: " + discount);
    }
}
