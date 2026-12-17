package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.creature.common.ActionType;

/**
 * What the planner decided this cycle: a fresh plan (non-null {@code plan}) or the next step of the plan kept from earlier.
 *
 * @param rank        the target's rank in the cycle's candidate set
 * @param action      the act to take
 * @param reason      {@link PlanReason#CACHED} for a kept step, otherwise why a new plan was made
 * @param plan        the new plan, null for a kept step
 * @param correlation the correlation of predicted against observed changes that was checked ({@code planner_values.corr}); for a
 *                    new plan, the one that made the planner drop the earlier plan; NaN when none was computed
 * @param planError   the mean squared error of the plan's predicted changes ({@code planner_values.e_plan}); NaN when none
 * @param stillError  the mean squared error of predicting no change at all ({@code planner_values.e_still}); NaN when none
 */
public record PlannerDecision(int rank, ActionType action, PlanReason reason, ScenePlan plan,
                              double correlation, double planError, double stillError) { }
