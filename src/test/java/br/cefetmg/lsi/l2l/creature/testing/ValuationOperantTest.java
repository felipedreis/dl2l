package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.Estimate;
import br.cefetmg.lsi.l2l.creature.bd.OperantUpdateState;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.Emotion;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyContext;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.stimuli.EvaluationStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The operant table learns per outcome: {@code Valuation} records {@code -arousalVariation} into the
 * {@code (target, executedAction)} cell for every {@code EvaluationStimulus} on a fruit or plant, on both the
 * legacy and the expectancy path, and ignores outcomes on the creature itself (like the legacy table).
 */
class ValuationOperantTest {

    private static final double[] H = new double[4];
    private static final double TOL = 1e-9;
    private static final Estimate PRIOR = new Estimate(0, 1, 1);

    /** Operant estimator on, focal drive off: the table does not depend on focus episodes. */
    private static LearningSettings settings(boolean expectancy) {
        return new LearningSettings(false, false, List.of(), expectancy, ExpectancyMode.DISCRETE,
                false, false, false, false, true, false, true);
    }

    private static TestingHarness harness(boolean expectancy) {
        return TestingHarness.builder().learningSettings(settings(expectancy)).build();
    }

    private static EvaluationStimulus outcome(WorldObjectType type, ActionType action, double arousalVariation) {
        return new EvaluationStimulus(new SequentialId(1), new SequentialId(2), new SequentialId(3), type, action,
                new Emotion(Constants.HUNGER), arousalVariation, new ExpectancyContext(Constants.HUNGER, 1.0));
    }

    private static Estimate cell(TestingHarness harness, WorldObjectType type, ActionType action) {
        Action probe = new Action(action, new Perception(type, new SequentialId(9), 33, 0));
        return harness.creature().operantStore().estimate(List.of(probe), H, null).get(0);
    }

    private static void deliver(TestingHarness harness, EvaluationStimulus evaluation) {
        harness.creature().valuation().tell(evaluation);
        harness.processUntilQuiescent();
    }

    @Test
    void aNutritiveEatOnAFruitRecordsTheDriveReductionOnTheLegacyPath() {
        TestingHarness harness = harness(false);
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -1.5));

        // the drive fell: sample = +1 (valence, not size); Q = (1 * 1 + 0) / (1 + 1)
        assertEquals(0.5, cell(harness, FruitType.RED_APPLE, ActionType.EAT).qValue(), TOL);
        assertEquals(PRIOR, cell(harness, FruitType.GREEN_APPLE, ActionType.EAT), "another object type");
        assertEquals(PRIOR, cell(harness, FruitType.RED_APPLE, ActionType.APPROACH), "another action");

        List<OperantUpdateState> rows = harness.bdSink().ofType(OperantUpdateState.class);
        assertEquals(1, rows.size());
        OperantUpdateState row = rows.get(0);
        assertEquals("RED_APPLE", row.getObjectType());
        assertEquals("EAT", row.getAction());
        assertEquals(1.0, row.getSample(), TOL);
        assertEquals(1.0, row.getN(), TOL);
        assertEquals(0.5, row.getQ(), TOL);
        assertEquals(1 / Math.sqrt(2), row.getSe(), TOL);
        assertEquals(1.0, row.getSigma(), TOL);
    }

    /** The Kalman cell behind the arbiter: the sample is the drive reduction, not a valence (docs/plans/operant-kalman-and-stop-rule.md). */
    private static LearningSettings kalmanSettings() {
        return new LearningSettings(false, false, List.of(), false, ExpectancyMode.DISCRETE,
                false, false, false, false, true, false, true, LearningSettings.ActionSelectorMode.ARBITER,
                2.0, 0.5, true, LearningSettings.ActionTendencySet.CAMPOS, false, false, 0.5, true,
                LearningSettings.OperantKind.KALMAN, LearningSettings.ArbiterStopRule.TOP_TWO, true,
                LearningSettings.DEFAULT_ARBITER_THETA);
    }

    @Test
    void underTheKalmanCellTheSampleIsTheDriveReductionAndTheRowCarriesWhatTheCellPredicted() {
        TestingHarness harness = TestingHarness.builder().learningSettings(kalmanSettings()).build();
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -0.3));   // the drive fell by 0.3
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, 0.1));    // the drive rose by 0.1

        List<OperantUpdateState> rows = harness.bdSink().ofType(OperantUpdateState.class);
        assertEquals(2, rows.size());
        assertEquals(0.3, rows.get(0).getSample(), TOL, "a fall of the drive is a positive sample in drive units, not +1");
        assertEquals(-0.1, rows.get(1).getSample(), TOL);
        assertEquals("ABSTAIN", rows.get(0).getBasisPrior(), "the cell had no opinion before its first outcome");
        assertTrue(Double.isNaN(rows.get(0).getQPrior()));
        assertEquals("OBSERVED", rows.get(1).getBasisPrior());
        assertEquals(rows.get(0).getQ(), rows.get(1).getQPrior(), TOL, "the second outcome was predicted by the first row's cell");
        assertEquals(0.3, rows.get(0).getQ(), TOL);
    }

    @Test
    void underTheKalmanCellTheLegacyValenceIsGone() {
        TestingHarness harness = TestingHarness.builder().learningSettings(kalmanSettings()).build();
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -1.5));
        assertEquals(1.5, harness.bdSink().ofType(OperantUpdateState.class).get(0).getSample(), TOL);
    }

    @Test
    void withLearningSwitchedOffTheTableStaysAtThePrior() {
        LearningSettings frozen = new LearningSettings(false, false, List.of(), false, ExpectancyMode.DISCRETE,
                false, false, false, false, true, false, true, LearningSettings.ActionSelectorMode.FILTER_BASED,
                2.0, 0.5, false);
        TestingHarness harness = TestingHarness.builder().learningSettings(frozen).build();
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -1.5));

        assertEquals(PRIOR, cell(harness, FruitType.RED_APPLE, ActionType.EAT));
        assertTrue(harness.bdSink().ofType(OperantUpdateState.class).isEmpty());
    }

    @Test
    void aHarmfulOutcomeRecordsANegativeSample() {
        TestingHarness harness = harness(false);
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, 2.0));

        assertEquals(-0.5, cell(harness, FruitType.RED_APPLE, ActionType.EAT).qValue(), TOL);
    }

    @Test
    void anOutcomeThatChangesNothingIsNegative() {
        // eating a gray apple (caloric value 0): the drive does not fall, so the valence is -1, as in Mapa and the legacy table
        TestingHarness harness = harness(false);
        deliver(harness, outcome(FruitType.GRAY_APPLE, ActionType.EAT, 0.0));

        assertEquals(-0.5, cell(harness, FruitType.GRAY_APPLE, ActionType.EAT).qValue(), TOL);
        assertEquals(-1.0, harness.bdSink().ofType(OperantUpdateState.class).get(0).getSample(), TOL);
    }

    @Test
    void theSampleIsTheValenceNotTheSize() {
        TestingHarness small = harness(false);
        TestingHarness large = harness(false);
        deliver(small, outcome(FruitType.RED_APPLE, ActionType.EAT, -0.01));
        deliver(large, outcome(FruitType.RED_APPLE, ActionType.EAT, -5.0));

        assertEquals(cell(small, FruitType.RED_APPLE, ActionType.EAT), cell(large, FruitType.RED_APPLE, ActionType.EAT));
    }

    @Test
    void theExpectancyPathRecordsTheSameValenceNotTheRpe() {
        TestingHarness harness = harness(true);
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -1.5));

        assertEquals(0.5, cell(harness, FruitType.RED_APPLE, ActionType.EAT).qValue(), TOL);
        assertEquals(1, harness.bdSink().ofType(OperantUpdateState.class).size());
    }

    @Test
    void aPlantTargetIsKept() {
        TestingHarness harness = harness(false);
        deliver(harness, outcome(PlantType.values()[0], ActionType.EAT, -1.0));

        assertEquals(0.5, cell(harness, PlantType.values()[0], ActionType.EAT).qValue(), TOL);
    }

    @Test
    void anOutcomeOnTheCreatureItselfIsIgnoredOnBothPaths() {
        for (boolean expectancy : new boolean[] {false, true}) {
            TestingHarness harness = harness(expectancy);
            deliver(harness, outcome(Self.get(), ActionType.SLEEP, -1.0));
            deliver(harness, outcome(Self.get(), ActionType.WANDER, -1.0));

            Action sleep = new Action(ActionType.SLEEP, new Perception(Self.get(), new SequentialId(7), 0, 0));
            assertEquals(PRIOR, harness.creature().operantStore().estimate(List.of(sleep), H, null).get(0));
            assertEquals(PRIOR, cell(harness, null, ActionType.WANDER));
            assertTrue(harness.bdSink().ofType(OperantUpdateState.class).isEmpty(), "expectancy=" + expectancy);
        }
    }

    @Test
    void successiveOutcomesAccumulateInOneCellWhateverTheDistance() {
        TestingHarness harness = harness(false);
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -1.0));
        deliver(harness, outcome(FruitType.RED_APPLE, ActionType.EAT, -1.0));

        // two samples of 1.0 (decay 0.995 on the count): n = 1.995, Q = n / (n + 1)
        double count = 0.995 + 1;
        assertEquals(count / (count + 1), cell(harness, FruitType.RED_APPLE, ActionType.EAT).qValue(), TOL);
        List<OperantUpdateState> rows = harness.bdSink().ofType(OperantUpdateState.class);
        assertEquals(List.of(0L, 1L), rows.stream().map(OperantUpdateState::getSeq).toList());
        assertEquals(count, rows.get(1).getN(), TOL);
    }
}
