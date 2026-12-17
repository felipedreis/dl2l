package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.creature.common.ActionType;

/**
 * The value of one first (act, target) of a plan: the best discounted total of V(K|H) over its rollouts to the plan's depth.
 *
 * @param rank   the target's rank in the cycle's candidate set
 * @param action the first act
 * @param value  the value ({@code planner_values.q})
 */
public record CandidateValue(int rank, ActionType action, double value) { }
