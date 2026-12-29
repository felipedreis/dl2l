package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.arbiter.ExecutedEstimate;

/**
 * What was told to the episode buffer about one cycle's decision.
 *
 * @param cycle    the decision cycle of this cycle's rows (equals {@code DecisionRecord.cycle}, the join key);
 *                 0 when nothing was told because there is no focus tracker
 * @param executed the executed action's estimates; null outside the arbiter mode
 */
public record ArbiterReport(long cycle, ExecutedEstimate executed) {
}
