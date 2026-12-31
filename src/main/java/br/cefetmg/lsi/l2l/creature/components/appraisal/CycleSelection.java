package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.actionSelector.SelectionContext;
import br.cefetmg.lsi.l2l.creature.arbiter.ArbitrationDecision;
import br.cefetmg.lsi.l2l.creature.common.Action;

import java.util.List;

/**
 * The selection of one cycle: its inputs and the selector's pick, before anything replaces that pick.
 *
 * @param chosen      the selector's pick
 * @param candidates  the candidate set it picked from
 * @param focus       the drive reading it was made under
 * @param context     what the selector was given
 * @param arbitration the arbiter's decision; null unless {@code actionSelector = ARBITER}
 */
public record CycleSelection(Action chosen, List<Action> candidates, FocusReading focus, SelectionContext context,
                             ArbitrationDecision arbitration) {
}
