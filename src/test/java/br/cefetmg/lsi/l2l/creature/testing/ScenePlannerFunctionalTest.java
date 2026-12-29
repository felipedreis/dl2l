package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.bd.DecisionPerceptState;
import br.cefetmg.lsi.l2l.creature.bd.DecisionStepState;
import br.cefetmg.lsi.l2l.creature.bd.PlannerValueState;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.stimuli.LuminousStimulus;
import br.cefetmg.lsi.l2l.stimuli.MechanicalStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The scene-model planner inside a creature: a hungry creature with a red apple in contact eats it, one plan row is marked chosen per cycle, runs repeat. */
class ScenePlannerFunctionalTest {

    private static final Point CREATURE_AT = new Point(100, 100);
    private static final Point BOUNDS = new Point(1000, 1000);
    private static final long SEED = 135L;

    private static LearningSettings settings(PlannerSettings planner) {
        return new LearningSettings(false, false, List.of(ActionSelectionType.TARGET_DISTANCE),
                false, ExpectancyMode.DISCRETE, false, true, false, false, true, true, true,
                LearningSettings.ActionSelectorMode.ARBITER,
                FocusTracker.Params.defaults().thetaOn(), FocusTracker.Params.defaults().thetaOff(),
                true, null, false, false, EngramKeyEncoder.DEFAULT_LAMBDA, true, null, null, true,
                LearningSettings.DEFAULT_ARBITER_THETA, true, LearningSettings.DEFAULT_ARBITER_EPSILON,
                LearningSettings.DEFAULT_APPROACH_COMMITMENT, LearningSettings.DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES, "", planner);
    }

    private static TestingHarness run(PlannerSettings planner, int cycles) {
        TestingHarness harness = TestingHarness.builder().learningSettings(settings(planner)).position(CREATURE_AT)
                .worldBoundaries(BOUNDS).seed(SEED).build();
        harness.creature().emotions().regulate(Constants.HUNGER, 3.0);
        double near = FullAppraisal.contactDistance(FruitType.RED_APPLE) * 0.5;
        for (int i = 0; i < cycles; i++) {
            harness.creature().setPosition(CREATURE_AT);
            harness.injectLuminous(
                    new LuminousStimulus(new SequentialId(42L), new SequentialId(43L), FruitType.RED_APPLE, new Point(CREATURE_AT.x + near, CREATURE_AT.y)),
                    new LuminousStimulus(new SequentialId(44L), new SequentialId(45L), FruitType.GREEN_APPLE, new Point(CREATURE_AT.x + 50, CREATURE_AT.y)));
            harness.tick();
        }
        return harness;
    }

    private static List<String> actions(TestingHarness harness) {
        return harness.bdSink().ofType(DecisionStepState.class).stream().map(DecisionStepState::getAction).toList();
    }

    @Test
    void aHungryCreatureWithAnAppleInContactEatsItWithBothModels() {
        for (String model : List.of("v3", "v4")) {
            TestingHarness harness = run(new PlannerSettings(model, 3, 2, 0.95), 1);
            assertEquals("EAT", actions(harness).get(0), model);
        }
    }

    @Test
    void oneRowPerCycleIsMarkedChosenAndThePlanOnlyAddsToTheLog() {
        TestingHarness harness = run(new PlannerSettings("v3", 10, 2, 0.95), 15);
        List<PlannerValueState> rows = harness.bdSink().ofType(PlannerValueState.class);
        assertFalse(rows.isEmpty());
        Map<Long, List<PlannerValueState>> byCycle = rows.stream().collect(Collectors.groupingBy(PlannerValueState::getCycle));
        assertEquals(actions(harness).size(), byCycle.size(), "a plan at every decision");
        for (List<PlannerValueState> g : byCycle.values()) {
            assertEquals(1, g.stream().filter(PlannerValueState::isChosen).count(), "exactly one chosen");
            for (PlannerValueState r : g) {
                if (r.isCached()) assertEquals("cached", r.getReason()); else assertTrue(Double.isFinite(r.getQ()), r.getCycle() + " " + r.getAction() + " q=" + r.getQ());
            }
        }
    }

    @Test
    void aPlanIsKeptWhileItHoldsAndTheReasonForANewOneIsLogged() {
        TestingHarness harness = run(new PlannerSettings("v3", 10, 2, 0.95), 30);
        List<PlannerValueState> chosen = harness.bdSink().ofType(PlannerValueState.class).stream().filter(PlannerValueState::isChosen).toList();
        long cached = chosen.stream().filter(PlannerValueState::isCached).count();
        long fresh = chosen.size() - cached;
        assertTrue(fresh >= 1, "the first cycle plans");
        assertEquals(30, chosen.size());
        java.util.Set<String> allowed = java.util.Set.of("fresh", "cached", "target_gone", "act_unavailable", "overridden",
                "mismatch", "error_vs_still");
        for (PlannerValueState r : chosen) assertTrue(allowed.contains(r.getReason()), r.getReason());
    }

    /** The red apple seen and touched (one object, two entries) and the green apple seen, every cycle. */
    private static TestingHarness runWithTouch(PlannerSettings planner, int cycles) {
        TestingHarness harness = TestingHarness.builder().learningSettings(settings(planner)).position(CREATURE_AT)
                .worldBoundaries(BOUNDS).seed(SEED).build();
        harness.creature().emotions().regulate(Constants.HUNGER, 3.0);
        double near = FullAppraisal.contactDistance(FruitType.RED_APPLE) * 0.5;
        for (int i = 0; i < cycles; i++) {
            harness.creature().setPosition(CREATURE_AT);
            harness.injectMechanical(new MechanicalStimulus(new SequentialId(42L), new SequentialId(46L), FruitType.RED_APPLE));
            harness.injectLuminous(
                    new LuminousStimulus(new SequentialId(42L), new SequentialId(43L), FruitType.RED_APPLE, new Point(CREATURE_AT.x + near, CREATURE_AT.y)),
                    new LuminousStimulus(new SequentialId(44L), new SequentialId(45L), FruitType.GREEN_APPLE, new Point(CREATURE_AT.x + 50, CREATURE_AT.y)));
            harness.tick();
        }
        return harness;
    }

    @Test
    void theObjectSlotModelsPlanAndTheChosenRowIsTheExecutedEntry() {
        for (String model : List.of("v5", "v6")) {
            TestingHarness harness = runWithTouch(new PlannerSettings(model, 4, 2, 0.95), 12);
            List<DecisionStepState> steps = harness.bdSink().ofType(DecisionStepState.class);
            List<PlannerValueState> rows = harness.bdSink().ofType(PlannerValueState.class);
            assertFalse(rows.isEmpty(), model);
            List<String> senses = harness.bdSink().ofType(DecisionPerceptState.class).stream().map(DecisionPerceptState::getSense).toList();
            assertTrue(senses.contains("TOUCHING") && senses.contains("SEEING"), model + ": the apple is reported by two senses " + senses);
            Map<Long, List<PlannerValueState>> chosenByCycle = rows.stream().filter(PlannerValueState::isChosen)
                    .collect(Collectors.groupingBy(PlannerValueState::getCycle));
            assertEquals(steps.size(), chosenByCycle.size(), model + ": a plan row chosen at every decision");
            assertTrue(rows.stream().filter(row -> !row.isCached()).allMatch(row -> Double.isFinite(row.getQ())), model);
            for (DecisionStepState step : steps) {
                List<PlannerValueState> chosen = chosenByCycle.get(step.getCycle());
                assertEquals(1, chosen.size(), model + " cycle " + step.getCycle());
                if (chosen.get(0).getAction().equals(step.getAction())) {
                    assertEquals(chosen.get(0).getTargetRank(), step.getTargetRank(), model + ": executed on the planned entry");
                }
            }
        }
    }

    @Test
    void theSameSeedGivesTheSameRun() {
        PlannerSettings settings = new PlannerSettings("v4", 5, 2, 0.95);
        assertEquals(actions(run(settings, 15)), actions(run(settings, 15)));
    }

    @Test
    void settingsAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> new PlannerSettings("v99", 10, 2, 0.95));
        assertThrows(IllegalArgumentException.class, () -> new PlannerSettings("", 10, 2, 0.95));
        for (String model : List.of("v3", "v4", "v5", "v6", "v7")) assertEquals(model, new PlannerSettings(model, 10, 2, 0.95).model());
        assertThrows(IllegalArgumentException.class, () -> new PlannerSettings("v3", 0, 2, 0.95));
        assertThrows(IllegalArgumentException.class, () -> new PlannerSettings("v3", 10, 0, 0.95));
        assertThrows(IllegalArgumentException.class, () -> new PlannerSettings("v3", 10, 2, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new PlannerSettings("v3", 10, 2, 0.95, 1.0));
    }
}
