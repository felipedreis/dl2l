package br.cefetmg.lsi.l2l.creature.planner;

/**
 * A node of the search tree: a scene reached by a sequence of (act, target) steps from the plan's first scene, with the
 * discounted value collected on the way.
 *
 * @param scene            the scene at this node (its arrays are not written after the node is made)
 * @param cumulativeValue  the discounted sum of V(K|H) from the first scene to here
 * @param firstStepIndex   which first (act, target) of the plan this node descends from (index into the plan's first steps)
 * @param parent           the node one step earlier, null at the first scene
 * @param slot             the slot acted on in the step that led here (-1 at the first scene)
 * @param actionIndex      the model's index of the act taken in that step (-1 at the first scene)
 */
record PlanNode(SceneState scene, double cumulativeValue, int firstStepIndex, PlanNode parent, int slot, int actionIndex) {

    /** The node of the plan's first scene. */
    static PlanNode start(SceneState scene) {
        return new PlanNode(scene, 0.0, 0, null, -1, -1);
    }
}
