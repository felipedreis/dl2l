package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Affordances;
import br.cefetmg.lsi.l2l.creature.common.Perception;

import java.util.ArrayList;
import java.util.List;

/** The candidate set of a cycle: what the perceptions afford, less the disabled actions and the orexin gate. */
public final class CandidateActions {

    private final DisabledActions disabledActions;
    private final boolean orexinGateEnabled;

    public CandidateActions(DisabledActions disabledActions, boolean orexinGateEnabled) {
        this.disabledActions = disabledActions;
        this.orexinGateEnabled = orexinGateEnabled;
    }

    /** With the orexin gate on, SLEEP is left out while the creature is too alert to sleep. */
    public List<Action> of(List<Perception> perceptions, double orexinTonic) {
        List<Action> actions = new ArrayList<>();
        for (Perception perception : perceptions) {
            actions.addAll(Affordances.actionsForPerception(perception));
        }
        actions.removeIf(candidate -> disabledActions.contains(candidate.type));
        if (orexinGateEnabled && orexinTonic >= Constants.OREXIN_SLEEP_GATE_THRESHOLD) {
            actions.removeIf(candidate -> candidate.type == ActionType.SLEEP);
        }
        return actions;
    }

    /** The action types one perception offers, less the disabled ones (no orexin gate). */
    public List<ActionType> offeredTypes(Perception perception) {
        return Affordances.actionsForPerception(perception).stream()
                .filter(offered -> !disabledActions.contains(offered.type))
                .map(offered -> offered.type)
                .toList();
    }
}
