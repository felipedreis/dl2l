package br.cefetmg.lsi.l2l.cluster.settings;

/**
 * The scene-model planner (docs/plans/a6-planner-in-creature.md). {@code model}: "v3" or "v4"; {@code depth}: cycles looked ahead;
 * {@code beam}: continuations kept for every first (act, target) at each depth; {@code discount}: per-cycle discount of the value
 * V(K|H) of the predicted drive change; the plan is kept and executed step by step while the changes the model predicted since planning stay positively correlated with the changes observed (whole scene and drives), and a new plan is made when they stop being so (a target that is gone or an act that is no longer allowed also forces one). Absent in {@link LearningSettings} (null) = the arbiter chooses as always.
 */
public record PlannerSettings(String model, int depth, int beam, double discount) {

    public static final int DEFAULT_DEPTH = 10;
    public static final int DEFAULT_BEAM = 2;
    public static final double DEFAULT_DISCOUNT = 0.95;

    public PlannerSettings {
        if (!"v3".equals(model) && !"v4".equals(model)) throw new IllegalArgumentException("plannerModel must be v3 or v4: " + model);
        if (depth < 1) throw new IllegalArgumentException("plannerDepth must be at least 1: " + depth);
        if (beam < 1) throw new IllegalArgumentException("plannerBeam must be at least 1: " + beam);
        if (!(discount > 0.0 && discount <= 1.0)) throw new IllegalArgumentException("plannerDiscount must be in (0, 1]: " + discount);
    }
}
