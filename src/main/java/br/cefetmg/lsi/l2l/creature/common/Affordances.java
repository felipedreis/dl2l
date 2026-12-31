package br.cefetmg.lsi.l2l.creature.common;

import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.Arrays;
import java.util.List;

/** What a creature may do with what it perceives: the actions each perception offers, and when an object is within reach. */
public final class Affordances {

    private Affordances() {
    }

    public static List<Action> actionsForPerception(Perception perception) {
        if (!perception.objectType.isDefined()) {
            return Arrays.asList(
                new Action(ActionType.SLEEP, perception),
                new Action(ActionType.WANDER, perception),
                new Action(ActionType.OBSERVE, perception)
            );
        }
        WorldObjectType type = perception.objectType.get();
        if (type instanceof Self) {
            return Arrays.asList(
                new Action(ActionType.SLEEP, perception),
                new Action(ActionType.WANDER, perception)
            );
        }
        if (perception.distance > contactDistance(type)) {
            return actionsAtDistance(perception);
        }
        return actionsAtContact(perception, type);
    }

    /**
     * Centre-to-centre distance at which the mouth reaches an object. Contact used to be only
     * the detector's {@code TouchStimulus} (distance exactly 0), which a step of up to MAX_STEP
     * can jump straight over once the creature is fast, so EAT stopped being a candidate
     * (issue #96). Anything inside mouth radius plus the object's own radius counts as contact.
     */
    public static double contactDistance(WorldObjectType type) {
        double objectRadius = 0;
        if (type instanceof FruitType fruit) {
            objectRadius = fruit.radius;
        } else if (type instanceof PlantType plant) {
            objectRadius = plant.radius;
        }
        return Constants.DEFAULT_MOUTH_RADIUS + objectRadius;
    }

    public static List<Action> actionsAtDistance(Perception perception) {
        // WANDER is always available so an exploratory (bored-but-content) creature can leave a
        // perceived object and explore, rather than only staring at it (OBSERVE). Kept last so the
        // priority-first filters still see APPROACH first.
        return Arrays.asList(
            new Action(ActionType.APPROACH, perception),
            new Action(ActionType.AVOID, perception),
            new Action(ActionType.SLEEP, perception),
            new Action(ActionType.OBSERVE, perception),
            new Action(ActionType.WANDER, perception)
        );
    }

    public static List<Action> actionsAtContact(Perception perception, WorldObjectType type) {
        // Painful plants (no heal) trigger escape instead of rest.
        ActionType restOrEscape = (type instanceof PlantType && ((PlantType) type).healAmount == 0)
                ? ActionType.ESCAPE : ActionType.SLEEP;
        return Arrays.asList(
            new Action(ActionType.EAT, perception),
            new Action(ActionType.AVOID, perception),
            new Action(restOrEscape, perception),
            new Action(ActionType.WANDER, perception)
        );
    }
}
