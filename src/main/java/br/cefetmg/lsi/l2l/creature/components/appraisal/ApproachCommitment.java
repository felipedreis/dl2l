package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;

import java.util.List;
import java.util.Random;

/**
 * Approach commitment (docs/experiments/a6_approach_recipe.md), a data-generating device that is off unless
 * {@code approachCommitment > 0}: the standard creature almost never approaches the same object for more than three
 * cycles in a row, which leaves the world model's long rollouts untestable. With the given probability, once APPROACH
 * is picked on an object, the creature keeps approaching it each following cycle until it reaches contact, the object
 * leaves the candidate set or the maximum is reached. The executed action replaces the pick exactly as the sleep gate
 * does, so the executed/chosen bookkeeping is unchanged: in the arbitration table the forced cycles read as executed
 * source OTHER_CANDIDATE (with the sleep lock off there is no other override).
 */
public final class ApproachCommitment {

    private final double probability;
    private final int maxCycles;
    private final Random random;

    private SequentialId committedTarget;
    private int cyclesLeft;

    public ApproachCommitment(double probability, int maxCycles, Random random) {
        this.probability = probability;
        this.maxCycles = maxCycles;
        this.random = random;
    }

    /** The action to carry on with: the committed approach while it holds, else the picked one. */
    public Action apply(Action picked, List<Action> candidates) {
        if (probability <= 0.0) {
            return picked;
        }
        if (committedTarget != null) {
            Action forced = approachTo(committedTarget, candidates);
            if (forced != null && cyclesLeft > 0) {
                cyclesLeft--;
                return forced;
            }
            committedTarget = null;
            cyclesLeft = 0;
        }
        if (picked.type == ActionType.APPROACH && picked.perception.id != null && random.nextDouble() < probability) {
            committedTarget = picked.perception.id;
            cyclesLeft = maxCycles - 1;
        }
        return picked;
    }

    private static Action approachTo(SequentialId target, List<Action> candidates) {
        for (Action candidate : candidates) {
            if (candidate.type == ActionType.APPROACH && target.equals(candidate.perception.id)) {
                return candidate;
            }
        }
        return null;
    }
}
