package br.cefetmg.lsi.l2l.creature.planner;

/**
 * One row of a model batch: act {@code actionIndex} on the object in {@code slot} of {@code node}'s scene. The model predicts the
 * scene after it, which becomes a child of {@code node}.
 *
 * @param node           the node expanded
 * @param slot           the slot acted on
 * @param actionIndex    the model's index of the act
 * @param firstStepIndex the first (act, target) the child descends from: this row's own index at the first depth, the node's after
 */
record Expansion(PlanNode node, int slot, int actionIndex, int firstStepIndex) { }
