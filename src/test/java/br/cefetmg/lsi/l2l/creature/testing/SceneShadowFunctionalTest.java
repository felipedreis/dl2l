package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.bd.DecisionStepState;
import br.cefetmg.lsi.l2l.creature.bd.ScenePredictionState;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.stimuli.LuminousStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The scene models in shadow mode inside a creature: rows are written for both models, and the creature's choices do not change. */
class SceneShadowFunctionalTest {

    private static final Point CREATURE_AT = new Point(100, 100);
    private static final Point BOUNDS = new Point(1000, 1000);
    private static final long SEED = 135L;
    private static final int CYCLES = 30;

    private static LearningSettings settings(String shadow) {
        return new LearningSettings(false, false, List.of(ActionSelectionType.TARGET_DISTANCE),
                false, ExpectancyMode.DISCRETE, false, true, false, false, true, true, true,
                LearningSettings.ActionSelectorMode.ARBITER,
                FocusTracker.Params.defaults().thetaOn(), FocusTracker.Params.defaults().thetaOff(),
                true, null, false, false, EngramKeyEncoder.DEFAULT_LAMBDA, true, null, null, true,
                LearningSettings.DEFAULT_ARBITER_THETA, true, LearningSettings.DEFAULT_ARBITER_EPSILON,
                LearningSettings.DEFAULT_APPROACH_COMMITMENT, LearningSettings.DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES, shadow, null);
    }

    private static TestingHarness run(String shadow) {
        TestingHarness harness = TestingHarness.builder().learningSettings(settings(shadow)).position(CREATURE_AT)
                .worldBoundaries(BOUNDS).seed(SEED).build();
        harness.creature().emotions().regulate(Constants.HUNGER, 3.0);
        double near = FullAppraisal.contactDistance(FruitType.RED_APPLE) * 0.5;
        for (int i = 0; i < CYCLES; i++) {
            harness.creature().setPosition(CREATURE_AT);
            harness.injectLuminous(
                    new LuminousStimulus(new SequentialId(42L), new SequentialId(43L), FruitType.RED_APPLE, new Point(CREATURE_AT.x + near, CREATURE_AT.y)),
                    new LuminousStimulus(new SequentialId(44L), new SequentialId(45L), FruitType.GREEN_APPLE, new Point(CREATURE_AT.x + 50, CREATURE_AT.y)));
            harness.tick();
        }
        return harness;
    }

    @Test
    void bothModelsWriteRowsForEveryCandidateOfEveryCycle() {
        TestingHarness harness = run("v3,v4");
        List<ScenePredictionState> rows = harness.bdSink().ofType(ScenePredictionState.class);
        List<DecisionStepState> steps = harness.bdSink().ofType(DecisionStepState.class);
        assertFalse(rows.isEmpty());
        Map<Long, Map<String, Long>> perCycle = rows.stream().collect(Collectors.groupingBy(ScenePredictionState::getCycle,
                Collectors.groupingBy(ScenePredictionState::getModel, Collectors.counting())));
        assertEquals(steps.stream().map(DecisionStepState::getCycle).collect(Collectors.toSet()), perCycle.keySet(), "rows at every decision cycle");
        for (Map<String, Long> m : perCycle.values()) {
            assertEquals(java.util.Set.of("v3", "v4"), m.keySet());
            assertEquals(m.get("v3"), m.get("v4"), "the same candidates for both models");
        }
        for (ScenePredictionState r : rows) {
            assertTrue(r.getTargetRank() == 0 || r.getTargetRank() == 1, "two perceptions in view");
            for (int i : new int[]{0, 4}) assertTrue(r.getV(i) >= 0 && r.getV(i) <= 1, "a probability");
            for (int i = 0; i < 9; i++) assertTrue(Double.isFinite(r.getV(i)));
        }
    }

    @Test
    void theCreatureChoosesTheSameWithAndWithoutTheShadow() {
        List<String> off = run("").bdSink().ofType(DecisionStepState.class).stream().map(DecisionStepState::getAction).toList();
        List<String> on = run("v3,v4").bdSink().ofType(DecisionStepState.class).stream().map(DecisionStepState::getAction).toList();
        assertFalse(off.isEmpty());
        assertEquals(off, on);
    }

    @Test
    void withTheShadowOffNoRowIsWritten() {
        assertTrue(run("").bdSink().ofType(ScenePredictionState.class).isEmpty());
    }
}
