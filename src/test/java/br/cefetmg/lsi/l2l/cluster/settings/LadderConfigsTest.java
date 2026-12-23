package br.cefetmg.lsi.l2l.cluster.settings;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ladder's simulation configs (docs/experiments/arbiter_ladder_recipe.md section 3): A2, A3 and A5 differ only in the
 * episodic flags, and A5 differs from A3 only in the fixed-order switch.
 */
class LadderConfigsTest {

    private static LearningSettings load(String name) {
        Config config = ConfigFactory.parseFile(new File("simulations/" + name)).resolve();
        return new Simulation(config).getLearningSettings();
    }

    @Test
    void a3IsA2PlusTheEpisodicControllerOnly() {
        LearningSettings a2 = load("p107_gate2_a2.conf");
        LearningSettings a3 = load("arbiter_a3.conf");
        assertFalse(a2.isEpisodicEstimatorEnabled());
        assertTrue(a3.isEpisodicEstimatorEnabled());
        assertFalse(a3.isArbiterFixedOrder());
        assertEquals(0.5, a3.getEpisodicKeyLambda(), 0.0);
        assertSameApartFromEpisodic(a2, a3);
    }

    @Test
    void a5IsA3WithTheFixedOrderSwitchOnly() {
        LearningSettings a3 = load("arbiter_a3.conf");
        LearningSettings a5 = load("arbiter_a5.conf");
        assertTrue(a5.isEpisodicEstimatorEnabled());
        assertTrue(a5.isArbiterFixedOrder());
        assertEquals(a3.getEpisodicKeyLambda(), a5.getEpisodicKeyLambda(), 0.0);
        assertSameApartFromEpisodic(a3, a5);
    }

    @Test
    void everyArmWithATrackerUsesTheSettledThresholdsAndTheClassicTendencies() {
        for (String name : new String[] {"p107_gate2_a1.conf", "p107_gate2_a2.conf", "arbiter_a3.conf", "arbiter_a5.conf"}) {
            LearningSettings settings = load(name);
            assertEquals(0.4, settings.getFocusThetaOn(), 0.0, name);
            assertEquals(0.15, settings.getFocusThetaOff(), 0.0, name);
            assertEquals(LearningSettings.ActionTendencySet.CAMPOS, settings.getActionTendencySet(), name);
            assertTrue(settings.isActionTendencyEnabled(), name);
            assertFalse(settings.isNeuromodulationEnabled(), name);
            assertFalse(settings.isExpectancyEnabled(), name);
            assertFalse(settings.isOrexinEnabled(), name);
            assertFalse(settings.isEndocrineEnabled(), name);
        }
    }

    @Test
    void theArmsOfThePlantsWorldAreTheSameArmsWithPlantsNoSleepLockAndNoTendency() {
        String[][] pairs = {{"p107_gate2_a2.conf", "p117_plants_a2.conf"}, {"arbiter_a3.conf", "p117_plants_a3.conf"},
                {"arbiter_a5.conf", "p117_plants_a5.conf"}};
        for (String[] p : pairs) {
            Simulation base = sim(p[0]);
            Simulation plants = sim(p[1]);
            LearningSettings baseSettings = base.getLearningSettings();
            LearningSettings plantsSettings = plants.getLearningSettings();
            assertTrue(baseSettings.isSleepHysteresisEnabled(), p[0]);
            assertFalse(plantsSettings.isSleepHysteresisEnabled(), p[1]);
            assertTrue(baseSettings.isActionTendencyEnabled(), p[0]);
            assertFalse(plantsSettings.isActionTendencyEnabled(), p[1]);
            assertSameApartFromEpisodic(baseSettings, plantsSettings, false);
            assertEquals(baseSettings.isEpisodicEstimatorEnabled(), plantsSettings.isEpisodicEstimatorEnabled(), p[1]);
            assertEquals(baseSettings.isArbiterFixedOrder(), plantsSettings.isArbiterFixedOrder(), p[1]);
            java.util.Map<String, Integer> quantities = new java.util.HashMap<>();
            plants.getWorldObjectSettings().forEach(objectSetting -> quantities.put(objectSetting.getType().name(), objectSetting.getQuantity()));
            assertEquals(java.util.Map.of("RED_APPLE", 100, "GREEN_APPLE", 100, "GRAY_APPLE", 300, "CACTUS", 140, "ALOE", 140), quantities, p[1]);
        }
    }

    @Test
    void theFactorialArmsCrossTheTwoPriorsOnTheSameWorldAndCap() {
        for (String arm : new String[] {"a3", "a5"}) {
            LearningSettings base = load(arm.equals("a3") ? "arbiter_a3.conf" : "arbiter_a5.conf");
            for (int lock = 0; lock <= 1; lock++) {
                for (int tend = 0; tend <= 1; tend++) {
                    String name = "p117_fact_" + arm + "_L" + lock + "T" + tend + ".conf";
                    Simulation sim = sim(name);
                    LearningSettings armSettings = sim.getLearningSettings();
                    assertEquals(lock == 1, armSettings.isSleepHysteresisEnabled(), name);
                    assertEquals(tend == 1, armSettings.isActionTendencyEnabled(), name);
                    assertEquals(base.isEpisodicEstimatorEnabled(), armSettings.isEpisodicEstimatorEnabled(), name);
                    assertEquals(base.isArbiterFixedOrder(), armSettings.isArbiterFixedOrder(), name);
                    assertEquals(60, sim.getMaxRuntimeMinutes(), name);
                    java.util.Map<String, Integer> quantities = new java.util.HashMap<>();
                    sim.getWorldObjectSettings().forEach(objectSetting -> quantities.put(objectSetting.getType().name(), objectSetting.getQuantity()));
                    assertEquals(java.util.Map.of("RED_APPLE", 100, "GREEN_APPLE", 100, "GRAY_APPLE", 300, "CACTUS", 140, "ALOE", 140), quantities, name);
                    assertSameApartFromEpisodic(base, armSettings, false);
                }
            }
        }
    }

    private static Simulation sim(String name) {
        return new Simulation(ConfigFactory.parseFile(new File("simulations/" + name)).resolve());
    }

    private static void assertSameApartFromEpisodic(LearningSettings expected, LearningSettings actual) {
        assertSameApartFromEpisodic(expected, actual, true);
    }

    private static void assertSameApartFromEpisodic(LearningSettings expected, LearningSettings actual, boolean sameTendency) {
        assertEquals(expected.getActionSelector(), actual.getActionSelector());
        assertEquals(expected.getEnabledFilters(), actual.getEnabledFilters());
        assertEquals(expected.isFocalDriveEnabled(), actual.isFocalDriveEnabled());
        assertEquals(expected.isOperantEstimatorEnabled(), actual.isOperantEstimatorEnabled());
        assertEquals(expected.isOperantLearningEnabled(), actual.isOperantLearningEnabled());
        assertEquals(expected.getFocusThetaOn(), actual.getFocusThetaOn(), 0.0);
        assertEquals(expected.getFocusThetaOff(), actual.getFocusThetaOff(), 0.0);
        assertEquals(expected.getActionTendencySet(), actual.getActionTendencySet());
        if (sameTendency) {
            assertEquals(expected.isActionTendencyEnabled(), actual.isActionTendencyEnabled());
        }
    }

    @Test
    void theKalmanCampaignsA5ControlIsTheFactorialsA5CellWithEverythingNewOff() {
        LearningSettings factorial = load("p117_fact_a5_L0T0.conf");
        LearningSettings a5 = load("p117_kal_a5_base.conf");
        assertTrue(a5.isArbiterFixedOrder());
        assertTrue(a5.isEpisodicEstimatorEnabled());
        assertFalse(a5.isActionTendencyEnabled());
        assertFalse(a5.isSleepHysteresisEnabled());
        for (LearningSettings settings : new LearningSettings[] {factorial, a5}) {
            assertEquals(LearningSettings.OperantKind.WELFORD, settings.getOperantKind());
            assertEquals(LearningSettings.ArbiterStopRule.TOP_TWO, settings.getArbiterStopRule());
            assertTrue(settings.isTimeoutZeroesApproach());
        }
    }

    @Test
    void theKalmanCampaignAddsTheThreeChangesToTheFactorialControlOneAtATime() {
        LearningSettings factorial = load("p117_fact_a3_L0T0.conf");
        LearningSettings base = load("p117_kal_a3_base.conf");
        LearningSettings mc = load("p117_kal_a3_mc.conf");
        LearningSettings kal = load("p117_kal_a3_kal.conf");
        LearningSettings all = load("p117_kal_a3_all.conf");
        // The control is the factorial cell, with today's behaviour on every new switch.
        for (LearningSettings settings : new LearningSettings[] {factorial, base}) {
            assertEquals(LearningSettings.OperantKind.WELFORD, settings.getOperantKind());
            assertEquals(LearningSettings.ArbiterStopRule.TOP_TWO, settings.getArbiterStopRule());
            assertTrue(settings.isTimeoutZeroesApproach());
            assertEquals(0.8, settings.getArbiterTheta(), 0.0);
            assertFalse(settings.isActionTendencyEnabled());
            assertFalse(settings.isSleepHysteresisEnabled());
            assertTrue(settings.isEpisodicEstimatorEnabled());
            assertFalse(settings.isArbiterFixedOrder());
        }
        assertFalse(mc.isTimeoutZeroesApproach());
        assertEquals(LearningSettings.OperantKind.WELFORD, mc.getOperantKind());
        assertEquals(LearningSettings.ArbiterStopRule.TOP_TWO, mc.getArbiterStopRule());
        assertFalse(kal.isTimeoutZeroesApproach());
        assertEquals(LearningSettings.OperantKind.KALMAN, kal.getOperantKind());
        assertEquals(LearningSettings.ArbiterStopRule.TOP_TWO, kal.getArbiterStopRule());
        assertFalse(all.isTimeoutZeroesApproach());
        assertEquals(LearningSettings.OperantKind.KALMAN, all.getOperantKind());
        assertEquals(LearningSettings.ArbiterStopRule.WHOLE_DRAW, all.getArbiterStopRule());
        for (LearningSettings settings : new LearningSettings[] {mc, kal, all}) {
            assertFalse(settings.isActionTendencyEnabled());
            assertFalse(settings.isSleepHysteresisEnabled());
            assertTrue(settings.isEpisodicEstimatorEnabled());
            assertFalse(settings.isArbiterFixedOrder());
            assertEquals(0.8, settings.getArbiterTheta(), 0.0);
        }
    }
}
