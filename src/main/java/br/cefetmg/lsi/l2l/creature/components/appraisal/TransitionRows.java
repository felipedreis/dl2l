package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.bd.DecisionPerceptState;
import br.cefetmg.lsi.l2l.creature.bd.DecisionStepState;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.Affordances;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.List;

/**
 * Plan A.3 (JEPA transition log): a cycle's {@code decision_steps} row and one {@code decision_percepts} row per
 * perception of the candidate set.
 */
final class TransitionRows {

    private TransitionRows() {
    }

    static void append(List<PersistenceState> batch, long creatureKey, long cycle, List<Perception> perceptions,
                       Action executed, FocusReading focus) {
        batch.add(new DecisionStepState(creatureKey, cycle, executed.type.name(),
                executed.getTarget() != null ? executed.getTarget().name() : null,
                executed.perception.id, focus.levels(), focus.focalDrive(), rankOf(executed.perception, perceptions)));
        for (int rank = 0; rank < perceptions.size(); rank++) {
            batch.add(percept(creatureKey, cycle, rank, perceptions.get(rank)));
        }
    }

    /** The entry of the candidate set the executed act used (the same object, not an equal one); -1 if none. */
    private static int rankOf(Perception used, List<Perception> perceptions) {
        for (int i = 0; i < perceptions.size(); i++) {
            if (perceptions.get(i) == used) return i;
        }
        return -1;
    }

    private static DecisionPerceptState percept(long creatureKey, long cycle, int rank, Perception perception) {
        WorldObjectType type = perception.objectType.getOrElse(null);
        // Contact as EngramKeyEncoder derives it: not the creature itself, and within the object's contact distance.
        boolean contact = type != null && !(type instanceof Self) && perception.distance <= Affordances.contactDistance(type);
        return new DecisionPerceptState(creatureKey, cycle, rank,
                perception.id != null ? perception.id.key : null, perception.id != null ? perception.id.sequential : null,
                type != null ? type.name() : null, perception.distance, perception.angle, contact,
                perception.state != null ? perception.state.name() : null);
    }
}
