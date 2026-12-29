package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;

import java.util.ArrayList;
import java.util.List;

/**
 * The beam search over the scene model's rollouts (docs/plans/a6-planner-in-creature.md). From the first scene, every (act, target)
 * the creature's own affordance rules allow is expanded, on the real scene at the first depth and on the predicted scene after
 * that; each depth is one batched model step per {@link #MAX_ROWS_PER_MODEL_CALL} rows. For every first (act, target) only its best
 * {@code beam} continuations are kept at each depth. A scene with no object left to act on keeps its total.
 */
final class RolloutSearch {

    /** Rows per model call: keeps one call's tensors bounded however wide a depth gets. */
    static final int MAX_ROWS_PER_MODEL_CALL = 1024;

    private final PlannerSettings settings;
    private final SceneModelStep modelStep;
    private final PlanCost cost;
    private final DisabledActions disabled;

    /** The expansions of one depth, and the nodes of the layer that had nothing to act on. */
    private record LayerExpansion(List<Expansion> expansions, List<PlanNode> nodesWithoutActs) { }

    /**
     * What the search found.
     *
     * @param firstSteps the expansions of the first depth: the plan's first (act, target) choices, indexed by {@link PlanNode#firstStepIndex()}
     * @param lastLayer  the nodes kept at the last depth reached
     */
    record Result(List<Expansion> firstSteps, List<PlanNode> lastLayer) { }

    RolloutSearch(PlannerSettings settings, SceneModelStep modelStep, PlanCost cost, DisabledActions disabled) {
        this.settings = settings;
        this.modelStep = modelStep;
        this.cost = cost;
        this.disabled = disabled;
    }

    Result search(PlanNode start) {
        List<PlanNode> layer = new ArrayList<>(List.of(start));
        List<Expansion> firstSteps = new ArrayList<>();
        for (int depth = 1; depth <= settings.depth(); depth++) {
            LayerExpansion expansion = expand(layer, depth == 1);
            if (expansion.expansions().isEmpty()) break;
            cost.addRows(expansion.expansions().size());
            List<PlanNode> children = predictChildren(expansion.expansions(), Math.pow(settings.discount(), depth - 1));
            if (depth == 1) {
                firstSteps = expansion.expansions();
            } else {
                children.addAll(expansion.nodesWithoutActs());   // nothing left to act on: the scene keeps its total
            }
            layer = keepBestContinuations(children, firstSteps.size(), settings.beam());
        }
        return new Result(firstSteps, layer);
    }

    /** Every afforded (act, target) of every node of the layer, in layer, slot and affordance order. */
    private LayerExpansion expand(List<PlanNode> layer, boolean firstDepth) {
        long start = System.nanoTime();
        List<Expansion> expansions = new ArrayList<>();
        List<PlanNode> nodesWithoutActs = new ArrayList<>();
        for (PlanNode node : layer) {
            int before = expansions.size();
            addExpansions(node, firstDepth, expansions);
            if (expansions.size() == before) nodesWithoutActs.add(node);
        }
        cost.addAffordance(System.nanoTime() - start);
        return new LayerExpansion(expansions, nodesWithoutActs);
    }

    private void addExpansions(PlanNode node, boolean firstDepth, List<Expansion> expansions) {
        SceneState scene = node.scene();
        for (int slot = 0; slot < scene.objects.count(); slot++) {
            if (!scene.present[slot]) continue;
            for (Action action : FullAppraisal.actionsForPerception(scene.perceptionOf(slot))) {
                int actionIndex = SceneEncoding.actionIndex(action.type);
                if (actionIndex < 0 || disabled.contains(action.type)) continue;
                int firstStepIndex = firstDepth ? expansions.size() : node.firstStepIndex();
                expansions.add(new Expansion(node, slot, actionIndex, firstStepIndex));
            }
        }
    }

    private List<PlanNode> predictChildren(List<Expansion> expansions, double discountWeight) {
        List<PlanNode> children = new ArrayList<>(expansions.size());
        EncodedHistories encoded = modelStep.encodeHistories(expansions);
        for (int from = 0; from < expansions.size(); from += MAX_ROWS_PER_MODEL_CALL) {
            int until = Math.min(expansions.size(), from + MAX_ROWS_PER_MODEL_CALL);
            modelStep.predictChildren(expansions.subList(from, until), encoded, discountWeight, children);
        }
        return children;
    }

    /**
     * The beam: for every first (act, target), in first-step order, its {@code beam} children with the highest total (stable for
     * equal totals, so the earlier-expanded child is kept).
     */
    static List<PlanNode> keepBestContinuations(List<PlanNode> children, int firstStepCount, int beam) {
        List<List<PlanNode>> byFirstStep = new ArrayList<>(firstStepCount);
        for (int firstStep = 0; firstStep < firstStepCount; firstStep++) byFirstStep.add(new ArrayList<>());
        for (PlanNode child : children) byFirstStep.get(child.firstStepIndex()).add(child);
        List<PlanNode> kept = new ArrayList<>();
        for (List<PlanNode> group : byFirstStep) {
            group.sort((first, second) -> Double.compare(second.cumulativeValue(), first.cumulativeValue()));
            kept.addAll(group.subList(0, Math.min(beam, group.size())));
        }
        return kept;
    }
}
