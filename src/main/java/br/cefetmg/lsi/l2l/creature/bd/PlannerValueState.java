package br.cefetmg.lsi.l2l.creature.bd;

import java.util.UUID;

/**
 * The scene-model planner's value of one first (act, target) of a decision cycle (docs/plans/a6-planner-in-creature.md): the best
 * discounted sum of V(K|H) over the planned depth that starts with it, and whether the planner chose it. {@code planMs} is the
 * time the whole plan of that cycle took. A cycle that executed the next step of an earlier plan has one row (the act taken, no value,
 * {@code cached}); {@code reason} says why a new plan was made (`e_plan` and `e_still` are the mean squared errors, in the model's own units, of the plan's predicted changes and of predicting no change, against the changes observed at that check; `corr` is the correlation of the step checked before it, NaN when none; fresh: none left; target_gone, act_unavailable, overridden, mismatch = correlation at or below the setting, error_vs_still = correlation undefined and the plan no better than "nothing changes"). Rows are immutable.
 */
public class PlannerValueState implements PersistenceState {

    private final UUID id = UUID.randomUUID();
    private final long creatureKey;
    private final long cycle;
    private final String action;
    private final int targetRank;
    private final double value;
    private final boolean chosen;
    private final double planMs;
    private final boolean cached;
    private final String reason;
    private final double corr;
    private final double ePlan;
    private final double eStill;

    public PlannerValueState(long creatureKey, long cycle, String action, int targetRank, double value, boolean chosen, double planMs, boolean cached, String reason, double corr, double ePlan, double eStill) {
        this.creatureKey = creatureKey;
        this.cycle = cycle;
        this.action = action;
        this.targetRank = targetRank;
        this.value = value;
        this.chosen = chosen;
        this.planMs = planMs;
        this.cached = cached;
        this.reason = reason;
        this.corr = corr;
        this.ePlan = ePlan;
        this.eStill = eStill;
    }

    public UUID getId() { return id; }
    public long getCreatureKey() { return creatureKey; }
    public long getCycle() { return cycle; }
    public String getAction() { return action; }
    public int getTargetRank() { return targetRank; }
    public double getQ() { return value; }
    public boolean isChosen() { return chosen; }
    public double getPlanMs() { return planMs; }
    public boolean isCached() { return cached; }
    public String getReason() { return reason; }
    public double getCorr() { return corr; }
    public double getEPlan() { return ePlan; }
    public double getEStill() { return eStill; }
}
