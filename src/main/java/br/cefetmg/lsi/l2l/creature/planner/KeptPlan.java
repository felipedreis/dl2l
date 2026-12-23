package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;

import java.util.ArrayDeque;
import java.util.List;

/**
 * The rest of the best path of the last plan, executed one step per cycle while it holds ({@link PlanValidity}). The search finds
 * a path of {@code depth} steps; its first step is executed when the plan is made, the others wait here. Also keeps the plan's
 * first scene, against which the changes observed later are measured.
 */
final class KeptPlan {

    private final ArrayDeque<PlanStep> steps = new ArrayDeque<>();
    private SceneState start;

    /** Keeps the steps after the first one of the path from {@code startNode} to {@code leaf}. */
    void replace(PlanNode startNode, PlanNode leaf) {
        steps.clear();
        start = startNode.scene();
        List<PlanNode> path = PlanChoice.pathTo(leaf);
        for (int stepIndex = 1; stepIndex < path.size(); stepIndex++) {
            PlanNode step = path.get(stepIndex);
            steps.addLast(new PlanStep(SceneEncoding.ACTIONS.get(step.actionIndex()), start.objects.objectId()[step.slot()],
                    path.get(stepIndex - 1).scene()));
        }
    }

    boolean isEmpty() {
        return steps.isEmpty();
    }

    /** The step due now (the plan must not be empty). */
    PlanStep next() {
        return steps.peekFirst();
    }

    /** The step due now was executed. */
    void advance() {
        steps.removeFirst();
    }

    void drop() {
        steps.clear();
    }

    /** The scene the plan was made from. */
    SceneState start() {
        return start;
    }
}
