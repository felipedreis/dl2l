package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.Creature;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.stimuli.CorticalStimulus;

import java.util.Random;
import java.util.function.Supplier;

/**
 * Converts an action into a motor command ({@link CorticalStimulus}).
 *
 * <p>Speed and focus defaults are scaled by behavioural efficiency (Yerkes-Dodson), clamped to
 * {@code [MIN_STEP, MAX_STEP]} and {@code [MIN_VISION_FIELD_OPENING, MAX_VISION_FIELD_OPENING]}. Each action type then
 * overrides the defaults as needed: APPROACH narrows focus linearly with proximity (attentional narrowing feedback
 * loop); SLEEP sets speed=0 and focus=0 (eye closed) while holding the current heading; EAT locks on the target at
 * contact.
 *
 * <p>The angle is an <em>absolute</em> world bearing in every branch, never a relative turn - so a branch that wants
 * "keep facing where I am facing" has to say so explicitly.
 */
public final class MotorProgram {

    private final SequentialId id;
    private final Supplier<SequentialId> stimulusIds;
    private final Creature creature;
    private final Random wanderRandom;

    public MotorProgram(SequentialId id, Supplier<SequentialId> stimulusIds, Creature creature, Random wanderRandom) {
        this.id = id;
        this.stimulusIds = stimulusIds;
        this.creature = creature;
        this.wanderRandom = wanderRandom;
    }

    public CorticalStimulus command(Action action, double behaviouralEfficiency) {
        Perception perception = action.perception;
        double defaultFocus = Math.max(Constants.MAX_VISION_FIELD_OPENING * behaviouralEfficiency, Constants.MIN_VISION_FIELD_OPENING);
        double defaultSpeed = Math.max(Constants.MAX_STEP * behaviouralEfficiency, Constants.MIN_STEP);

        return switch (action.type) {
            // 45° offset from target direction (pass by, not head-on)
            case AVOID -> cortical(action, perception.angle + Math.PI / 4, defaultFocus, defaultSpeed);
            // run directly away from threat
            case ESCAPE -> cortical(action, perception.angle + Math.PI, defaultFocus, defaultSpeed);
            case APPROACH -> cortical(action, perception.angle, approachFocus(perception), defaultSpeed);
            case EAT -> cortical(action, perception.angle, Constants.MIN_VISION_FIELD_OPENING, 0);
            case WANDER -> cortical(action, wanderHeading(), defaultFocus, defaultSpeed);
            case OBSERVE -> cortical(action, perception.angle, Constants.MAX_VISION_FIELD_OPENING, 0);
            // focus=0.0: eye closed; gate enforced in Eye.onReceive (< MIN check).
            // Heading is the CURRENT vision-field position, not 0: the angle here is an
            // absolute world bearing (Point.angleAlpha == atan2(dy, dx)), so the literal
            // 0 this used to pass rotated the creature to face due east on every sleep
            // cycle. With speed 0 that never showed up as movement, but it is applied -
            // it reached the eye as setVisionFieldPosition(0) and was visible in the UI
            // as a snap to the right, measured at 78% of frames pegged to a bit-exact
            // 0.0 and 4.3 transitions/s. It also decided where the creature was looking
            // on waking, biasing first perception eastward. Sleeping should not steer.
            case SLEEP -> cortical(action, creature.getVisionFieldPosition(), 0.0, 0);
            // TURN, TOUCH, PLAY are not yet wired into action selection; fall back to defaults.
            default -> cortical(action, perception.angle, defaultFocus, defaultSpeed);
        };
    }

    /** Narrow focus as the creature nears its target; wide field at max range, locked at contact. */
    private static double approachFocus(Perception perception) {
        return Constants.MIN_VISION_FIELD_OPENING
                + (Constants.MAX_VISION_FIELD_OPENING - Constants.MIN_VISION_FIELD_OPENING)
                * Math.min(perception.distance / Constants.DEFAULT_VISION_FIELD_RADIUS, 1.0);
    }

    /**
     * A symmetric random turn of at most MAX_ROTATE_ANGLE degrees around the CURRENT HEADING.
     * perception.angle is the bearing to the perceived object, so turning around it made WANDER walk
     * toward whatever the creature was looking at: next to an uneatable apple (EAT probability learned
     * down to 0) it could never leave (issue #97: position spread ~10 px for the last 60% of life).
     */
    private double wanderHeading() {
        return creature.getVisionFieldPosition()
                + (2 * wanderRandom.nextDouble() - 1) * Math.toRadians(Constants.MAX_ROTATE_ANGLE);
    }

    private CorticalStimulus cortical(Action action, double angle, double focus, double speed) {
        return new CorticalStimulus(id, stimulusIds.get(), action.type, action.perception.id, angle, focus, speed);
    }
}
