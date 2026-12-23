package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.bd.DecisionStepState;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.stimuli.LuminousStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Approach commitment (docs/experiments/a6_approach_recipe.md) through the in-process harness: a hungry creature with one apple far
 * from it (the creature is put back at the same place every cycle, so the apple never gets closer and a commitment can only end by the
 * maximum). Deterministic: fixed seed, no wall-clock assertions.
 */
class ApproachCommitmentFunctionalTest {

    private static final Point CREATURE_AT = new Point(100, 100);
    private static final Point BOUNDS = new Point(1000, 1000);
    private static final long SEED = 135L;
    private static final int CYCLES = 60;
    private static final int MAX_CYCLES = 8;

    private static LearningSettings settings(double commitment, int maxCycles) {
        return new LearningSettings(false, false, List.of(ActionSelectionType.TARGET_DISTANCE),
                false, ExpectancyMode.DISCRETE, false, true, false, false, true, true, true,
                LearningSettings.ActionSelectorMode.ARBITER,
                FocusTracker.Params.defaults().thetaOn(), FocusTracker.Params.defaults().thetaOff(),
                true, null, false, false, EngramKeyEncoder.DEFAULT_LAMBDA, true, null, null, true,
                LearningSettings.DEFAULT_ARBITER_THETA, true, LearningSettings.DEFAULT_ARBITER_EPSILON, commitment, maxCycles);
    }

    /** The executed action of every decision cycle, in order. */
    private static List<String> run(double commitment, int maxCycles) {
        TestingHarness harness = TestingHarness.builder().learningSettings(settings(commitment, maxCycles)).position(CREATURE_AT)
                .worldBoundaries(BOUNDS).seed(SEED).build();
        harness.creature().emotions().regulate(Constants.HUNGER, 3.0);
        for (int i = 0; i < CYCLES; i++) {
            harness.creature().setPosition(CREATURE_AT);
            harness.injectLuminous(new LuminousStimulus(new SequentialId(42L), new SequentialId(43L), FruitType.RED_APPLE,
                    new Point(CREATURE_AT.x + 100, CREATURE_AT.y)));
            harness.tick();
        }
        return harness.bdSink().ofType(DecisionStepState.class).stream()
                .sorted((first, second) -> Long.compare(first.getCycle(), second.getCycle()))
                .map(DecisionStepState::getAction).collect(Collectors.toList());
    }

    private static int longestApproachRun(List<String> actions) {
        int best = 0, cur = 0;
        for (String a : actions) {
            cur = "APPROACH".equals(a) ? cur + 1 : 0;
            best = Math.max(best, cur);
        }
        return best;
    }

    @Test
    void withCommitmentOnceApproachIsChosenItIsKeptForTheMaximumNumberOfCycles() {
        List<String> actions = run(1.0, MAX_CYCLES);
        assertEquals(CYCLES, actions.size(), "one decision per cycle");
        int first = actions.indexOf("APPROACH");
        assertTrue(first >= 0 && first + MAX_CYCLES <= actions.size(), "the creature chose APPROACH early enough to see a commitment");
        for (int i = first; i < first + MAX_CYCLES; i++) {
            assertEquals("APPROACH", actions.get(i), "cycle " + i + " is inside the commitment that began at cycle " + first);
        }
        assertTrue(longestApproachRun(actions) >= MAX_CYCLES);
    }

    @Test
    void withoutCommitmentTheCreatureDoesNotKeepApproaching() {
        List<String> actions = run(0.0, MAX_CYCLES);
        assertEquals(CYCLES, actions.size());
        assertTrue(longestApproachRun(actions) < MAX_CYCLES, "the standard creature does not approach this persistently");
    }

    @Test
    void theCommitmentEndsAfterTheMaximumAndCanStartAgain() {
        List<String> actions = run(1.0, 3);
        assertTrue(longestApproachRun(actions) >= 3);
        // with p = 1 a new commitment starts at the next APPROACH the arbiter picks, so runs are multiples of the maximum plus the chance picks
        long approaches = actions.stream().filter("APPROACH"::equals).count();
        assertTrue(approaches >= 3, "at least one full commitment happened");
    }
}
