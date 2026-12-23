package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.ObjectSceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelScales;

import java.util.List;

/**
 * The rule for keeping a plan (docs/plans/a6-planner-in-creature.md, "Keeping a plan"): the next step still holds while its target
 * is in view, its act is still allowed on it, and the changes the model predicted since planning are correlated with the changes
 * observed above the {@code plannerCorrelation} setting. When the correlation is undefined (one of the two vectors does not vary)
 * the plan stays while its squared error is below {@link #ERROR_LIMIT} or below that of predicting no change at all.
 */
final class PlanValidity {

    /**
     * Squared-error limit of the fallback, in the model's one-step units, so 1 is one typical one-step change. In the first smoke
     * every replan of the earlier "must beat nothing-changes" rule came in a scene that did not change at all, with plan errors
     * (median 0.2) smaller than those of the steps it kept (median 1.0).
     */
    static final double ERROR_LIMIT = 1.0;

    /**
     * The outcome of checking the next step.
     *
     * @param targetRank the step's target in this cycle's candidate set, -1 when gone
     * @param dropReason why the plan must be dropped, null when the step holds
     * @param match      the comparison made ({@link PredictionMatch#NONE} when the step failed before it)
     */
    record Check(int targetRank, PlanReason dropReason, PredictionMatch match) {
        boolean holds() {
            return dropReason == null;
        }
    }

    private PlanValidity() { }

    static Check check(PlanStep step, SceneState start, List<Perception> candidates, double[] levels, List<Action> possible,
                       SceneModelScales scales, double correlationThreshold) {
        int targetRank = rankOf(step.target(), candidates, start.objects.objectSlots());
        if (targetRank < 0) return new Check(targetRank, PlanReason.TARGET_GONE, PredictionMatch.NONE);
        if (!isAllowed(step, candidates.get(targetRank), possible)) {
            return new Check(targetRank, PlanReason.ACT_UNAVAILABLE, PredictionMatch.NONE);
        }
        PredictionMatch match = PredictionComparison.compare(start, step.expectedScene(), candidates, levels, scales);
        return new Check(targetRank, dropReason(match, correlationThreshold), match);
    }

    /**
     * The rank of the entry an act on {@code target} is executed on: for v5/v6 ({@code objectSlots}) the object's execution entry
     * ({@link ObjectSceneEncoding#executionRankOf}: its first sight or smell entry, else its first entry), for v3/v4 its first entry;
     * -1 when the object is not in the list (or no id).
     */
    static int rankOf(SequentialId target, List<Perception> candidates, boolean objectSlots) {
        return objectSlots ? ObjectSceneEncoding.executionRankOf(target, candidates) : rankOf(target, candidates);
    }

    /** The rank of the first candidate with this id, -1 when none (or no id). */
    static int rankOf(SequentialId target, List<Perception> candidates) {
        for (int rank = 0; rank < candidates.size(); rank++) {
            if (target != null && target.equals(candidates.get(rank).id)) return rank;
        }
        return -1;
    }

    /** True when the creature's possible actions this cycle include the step's act on this very perception. */
    private static boolean isAllowed(PlanStep step, Perception target, List<Action> possible) {
        return possible.stream().anyMatch(action -> action.type == step.action() && action.perception == target);
    }

    /** Why the comparison drops the plan: a correlation at or below the threshold, or, when it is undefined, too large an error; null when it holds. */
    static PlanReason dropReason(PredictionMatch match, double correlationThreshold) {
        if (!Double.isNaN(match.correlation())) {
            return match.correlation() <= correlationThreshold ? PlanReason.MISMATCH : null;
        }
        boolean errorAcceptable = match.planError() < ERROR_LIMIT || match.planError() < match.stillError();
        return errorAcceptable ? null : PlanReason.ERROR_VS_STILL;
    }
}
