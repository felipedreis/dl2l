package br.cefetmg.lsi.l2l.creature.planner;

/**
 * Why the planner acted as it did this cycle: it made a plan (and why the earlier one was dropped), or it executed the next step of
 * the plan it keeps. The {@link #code()} is what {@code planner_values.reason} stores, so the codes must not change.
 */
public enum PlanReason {
    /** First plan, or the kept plan ran out of steps. */
    FRESH("fresh"),
    /** The next step of the kept plan was executed. */
    CACHED("cached"),
    /** The kept plan's next target is no longer in the candidate set. */
    TARGET_GONE("target_gone"),
    /** The kept plan's next act is no longer allowed on its target. */
    ACT_UNAVAILABLE("act_unavailable"),
    /** The creature executed something else than the planner asked for (a gate or another rule overrode it). */
    OVERRIDDEN("overridden"),
    /** The predicted and observed changes were correlated at or below the setting. */
    MISMATCH("mismatch"),
    /** The correlation was undefined and the plan's squared error was too large (see {@link PlanValidity}). */
    ERROR_VS_STILL("error_vs_still");

    private final String code;

    PlanReason(String code) {
        this.code = code;
    }

    /** The reason as stored in {@code planner_values.reason}. */
    public String code() {
        return code;
    }
}
