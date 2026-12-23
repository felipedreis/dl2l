package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Choosing from a finished search: the value of each first (act, target) is the best total among its rollouts; the planner takes
 * the highest, breaking ties at random with the creature's seeded generator, and the path it executes is that first step's best rollout.
 */
final class PlanChoice {

    /** Values closer than this count as tied: they differ only by floating-point rounding of the same sums. */
    static final double TIE_TOLERANCE = 1e-9;

    private PlanChoice() { }

    /** Every first (act, target) with the best total of its rollouts that reached the last depth, in first-step order. */
    static List<CandidateValue> valuesOf(RolloutSearch.Result result, SceneObjects objects) {
        double[] best = new double[result.firstSteps().size()];
        Arrays.fill(best, Double.NEGATIVE_INFINITY);
        for (PlanNode node : result.lastLayer()) {
            best[node.firstStepIndex()] = Math.max(best[node.firstStepIndex()], node.cumulativeValue());
        }
        List<CandidateValue> values = new ArrayList<>(best.length);
        for (int firstStep = 0; firstStep < best.length; firstStep++) {
            Expansion step = result.firstSteps().get(firstStep);
            values.add(new CandidateValue(objects.candidateRank()[step.slot()], SceneEncoding.ACTIONS.get(step.actionIndex()), best[firstStep]));
        }
        return values;
    }

    /** The index of the value taken: the highest, or one of those within {@link #TIE_TOLERANCE} of it, drawn uniformly. */
    static int pickBest(List<CandidateValue> values, Random random) {
        double top = Double.NEGATIVE_INFINITY;
        for (CandidateValue value : values) top = Math.max(top, value.value());
        List<Integer> tied = new ArrayList<>();
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index).value() >= top - TIE_TOLERANCE) tied.add(index);
        }
        return tied.get(random.nextInt(tied.size()));
    }

    /** The rollout of {@code firstStepIndex} with the highest total (the earliest of equal ones). */
    static PlanNode bestLeaf(List<PlanNode> lastLayer, int firstStepIndex) {
        PlanNode best = null;
        for (PlanNode node : lastLayer) {
            if (node.firstStepIndex() == firstStepIndex && (best == null || node.cumulativeValue() > best.cumulativeValue())) best = node;
        }
        return best;
    }

    /** The steps from the first scene to {@code leaf}, first step first (the first scene itself excluded). */
    static List<PlanNode> pathTo(PlanNode leaf) {
        List<PlanNode> path = new ArrayList<>();
        for (PlanNode node = leaf; node != null && node.parent() != null; node = node.parent()) path.add(0, node);
        return path;
    }
}
