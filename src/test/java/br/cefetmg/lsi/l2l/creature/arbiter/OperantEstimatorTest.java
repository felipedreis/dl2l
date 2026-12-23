package br.cefetmg.lsi.l2l.creature.arbiter;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests of {@link OperantEstimator} and {@link WelfordTable} against the real implementation.

 */
class OperantEstimatorTest {

    private static final String HUNGER = "hunger";
    private static final String SLEEP = "sleep";
    private static final double[] H = {0.0, 0.0, 0.0, 0.0};
    private static final double TOL = 1e-9;

    private static Action act(ActionType type, WorldObjectType obj, double distance, int id) {
        return new Action(type, new Perception(obj, new SequentialId(id), distance, 0));
    }

    private static Action noObject(ActionType type, double distance, int id) {
        return act(type, null, distance, id);
    }

    // The tests that do not vary the drive read the hunger cell.
    private static Estimate one(ValueEstimator estimator, Action action) {
        return oneIn(estimator, action, HUNGER);
    }

    private static Estimate oneIn(ValueEstimator estimator, Action action, String focalDrive) {
        return estimator.estimate(List.of(action), H, focalDrive).get(0);
    }

    // ---- Done-when property (#88) ----------------------------------------------------------

    @Test
    void constantPositiveValueShrinksQAndNarrowsSeAtEveryStep() {
        OperantEstimator estimator = new OperantEstimator();
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        double prevQ = Double.NEGATIVE_INFINITY;
        double prevSe = Double.POSITIVE_INFINITY;
        Estimate last = null;
        for (int k = 1; k <= 50; k++) {
            estimator.record(eat, 0.5);
            last = one(estimator, eat);
            assertTrue(last.qValue() <= 0.5, "Q must never exceed the mean: " + last.qValue());
            assertTrue(last.qValue() >= prevQ, "Q must rise monotonically toward the mean at step " + k);
            assertTrue(last.se() > 0, "SE never collapses to 0, even for a constant outcome");
            assertTrue(last.se() < prevSe, "SE must narrow strictly at step " + k);
            prevQ = last.qValue();
            prevSe = last.se();
        }
        assertTrue(last.qValue() > 0 && last.qValue() < 0.5, "Q after 50 must be shrunk below 0.5: " + last.qValue());
    }

    @Test
    void constantNegativeValueShrinksQTowardMeanFromBelow() {
        OperantEstimator estimator = new OperantEstimator();
        Action eat = act(ActionType.EAT, FruitType.ROTTEN_APPLE, 10, 1);
        double prevQ = Double.POSITIVE_INFINITY;
        double prevSe = Double.POSITIVE_INFINITY;
        for (int k = 1; k <= 50; k++) {
            estimator.record(eat, -0.5);
            Estimate est = one(estimator, eat);
            assertTrue(est.qValue() >= -0.5, "Q must never fall below the mean: " + est.qValue());
            assertTrue(est.qValue() <= prevQ, "Q must fall monotonically toward the mean at step " + k);
            assertTrue(est.se() > 0, "SE never collapses to 0, even for a constant outcome");
            assertTrue(est.se() < prevSe, "SE must narrow strictly at step " + k);
            prevQ = est.qValue();
            prevSe = est.se();
        }
    }

    @Test
    void equalMeanCellsWithFewerObservationsHaveSmallerMagnitudeQ() {
        for (double mean : new double[] {0.5, -0.5}) {
            OperantEstimator estimator = new OperantEstimator();
            Action few = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
            Action many = act(ActionType.EAT, FruitType.GREEN_APPLE, 10, 2);
            for (int i = 0; i < 5; i++) {
                estimator.record(few, mean);
            }
            for (int i = 0; i < 50; i++) {
                estimator.record(many, mean);
            }
            double q5 = one(estimator, few).qValue();
            double q50 = one(estimator, many).qValue();
            assertTrue(Math.abs(q5) <= Math.abs(q50), "|Q_5| <= |Q_50| for mean " + mean);
            assertTrue(Math.abs(q50) <= Math.abs(mean), "|Q_50| <= |mean| for mean " + mean);
        }
    }

    // ---- Unseen cells, Welford, decay ------------------------------------------------------

    @Test
    void unseenCellIsUninformed() {
        Estimate estimate = one(new OperantEstimator(), act(ActionType.EAT, FruitType.RED_APPLE, 10, 1));
        assertEquals(new Estimate(0, 1, 1), estimate);
    }

    @Test
    void decayOneMatchesBatchMeanAndSampleSd() {
        Random rnd = new Random(42);
        List<Double> values = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            values.add(rnd.nextGaussian() * 2 + 0.7);
        }
        OperantEstimator estimator = new OperantEstimator(1.0);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        for (double v : values) {
            estimator.record(eat, v);
        }

        int count = values.size();
        double mean = values.stream().mapToDouble(Double::doubleValue).sum() / count;
        double ss = values.stream().mapToDouble(value -> (value - mean) * (value - mean)).sum();
        double sd = Math.sqrt(ss / (count - 1));

        Estimate est = one(estimator, eat);
        assertEquals(count * mean / (count + 1), est.qValue(), TOL);
        double sigma = Math.sqrt((1.0 + (count - 1) * sd * sd) / count);
        assertEquals(sigma, est.sigma(), TOL);
        assertEquals(sigma / Math.sqrt(count + 1), est.se(), TOL);
        assertEquals(sd, est.sigma(), 0.01, "converges to the sample SD with much evidence");
    }

    @Test
    void decayedCountFollowsClosedForm() {
        double decay = 0.9;
        OperantEstimator estimator = new OperantEstimator(decay);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        for (int k = 1; k <= 7; k++) {
            estimator.record(eat, 1.0);
            // With constant V = 1 the mean is 1, so Q = n / (n + 1) and n = Q / (1 - Q).
            double qValue = one(estimator, eat).qValue();
            double count = qValue / (1 - qValue);
            double closedForm = (1 - Math.pow(decay, k)) / (1 - decay);
            assertEquals(closedForm, count, TOL, "decayed count after " + k + " updates");
        }
    }

    @Test
    void defaultDecayIsHalfPercentLessThanOne() {
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        OperantEstimator defaults = new OperantEstimator();
        OperantEstimator explicit = new OperantEstimator(0.995);
        OperantEstimator noForgetting = new OperantEstimator(1.0);
        for (int i = 0; i < 30; i++) {
            double sample = i % 3 == 0 ? 1.0 : -0.25;
            defaults.record(eat, sample);
            explicit.record(eat, sample);
            noForgetting.record(eat, sample);
        }
        assertEquals(one(explicit, eat), one(defaults, eat));
        assertTrue(!one(noForgetting, eat).equals(one(defaults, eat)), "default must forget, unlike decay 1");
    }

    @Test
    void oldEvidenceFadesUnderDecay() {
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        OperantEstimator decayed = new OperantEstimator(0.9);
        OperantEstimator kept = new OperantEstimator(1.0);
        decayed.record(eat, 100.0);
        kept.record(eat, 100.0);
        for (int i = 0; i < 50; i++) {
            decayed.record(eat, 0.0);
            kept.record(eat, 0.0);
        }
        // Undecayed mean is 100/51 (about 1.96); with 0.9 the outlier's weight is 0.9^50 (about 0.005).
        assertTrue(one(kept, eat).qValue() > 1.5, "without decay the outlier keeps its influence");
        assertTrue(one(decayed, eat).qValue() < 0.1, "with decay the outlier has faded");
    }

    // ---- Sigma prior and SE ----------------------------------------------------------------

    @Test
    void sigmaStaysAtPriorBeforeThreeObservations() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        estimator.record(eat, 0.3);
        estimator.record(eat, 0.3);
        Estimate est = one(estimator, eat);
        assertEquals(Math.sqrt(0.5), est.sigma(), TOL, "identical values: prior blended with zero sample spread");
        assertEquals(0.3 * 2 / 3, est.qValue(), TOL);
        assertEquals(Math.sqrt(0.5) / Math.sqrt(3), est.se(), TOL);
    }

    @Test
    void sigmaIsThePriorAtOneObservationAndFallsWithoutAStepAfterwards() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        assertEquals(1.0, one(estimator, eat).sigma(), 0.0, "unseen");
        double prev = 1.0;
        for (int k = 1; k <= 6; k++) {
            estimator.record(eat, 0.3);
            double sigma = one(estimator, eat).sigma();
            assertEquals(Math.sqrt(1.0 / k), sigma, TOL, "constant outcome: sqrt(1/n) at n=" + k);
            assertTrue(prev - sigma < 0.3, "no step at n=" + k + ": " + prev + " -> " + sigma);
            prev = sigma;
        }
    }

    @Test
    void sigmaBlendsSampleVarianceWithThePriorFromThreeObservations() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        for (double v : new double[] {1, 2, 4}) {
            estimator.record(eat, v);
        }
        // mean 7/3; sample variance 7/3; blended with the prior (1 observation of variance 1):
        // (1 + 2 * 7/3) / 3.
        assertEquals(Math.sqrt((1 + 2 * 7.0 / 3.0) / 3), one(estimator, eat).sigma(), TOL);
    }

    @Test
    void constantOutcomeKeepsSigmaPositiveSoCalibrationAndDecisivenessStayDefined() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        for (int i = 0; i < 100; i++) {
            estimator.record(eat, 0.5);
        }
        Estimate est = one(estimator, eat);
        assertTrue(est.sigma() > 0 && est.se() > 0);
        assertTrue(est.sigma() < 0.2, "and still shrinks with evidence: " + est.sigma());
    }

    @Test
    void sigmaDoesNotShrinkWithEvidenceButSeDoes() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        for (int i = 0; i < 4; i++) {
            estimator.record(eat, i % 2);
        }
        Estimate early = one(estimator, eat);
        for (int i = 4; i < 40; i++) {
            estimator.record(eat, i % 2);
        }
        Estimate late = one(estimator, eat);
        assertTrue(late.se() < early.se() / 2, "SE shrinks with evidence");
        assertEquals(0.5, late.sigma(), 0.05, "sigma converges to the outcome's own spread, not to 0");
        assertTrue(late.sigma() > 0.4, "outcome stays noisy");
    }

    // ---- Cells, bins, NONE buckets ---------------------------------------------------------

    @Test
    void cellsAreSeparatedByObjectTypeAndAction() {
        OperantEstimator estimator = new OperantEstimator();
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        for (int i = 0; i < 5; i++) {
            estimator.record(eat, 1.0);
        }
        Estimate seen = one(estimator, eat);
        assertTrue(seen.qValue() > 0);
        assertEquals(seen, one(estimator, eat), "same cell reads the same");

        assertEquals(new Estimate(0, 1, 1), one(estimator, act(ActionType.EAT, FruitType.GREEN_APPLE, 10, 2)), "object type");
        assertEquals(new Estimate(0, 1, 1), one(estimator, act(ActionType.APPROACH, FruitType.RED_APPLE, 10, 4)), "action type");
    }

    @Test
    void theKeyHasNeitherDriveNorDistance() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        // One cell, trained from perceptions at three distances; read under three focal drives.
        estimator.record(act(ActionType.EAT, FruitType.RED_APPLE, 10, 1), 1.0);
        estimator.record(act(ActionType.EAT, FruitType.RED_APPLE, 75, 2), 1.0);
        estimator.record(act(ActionType.EAT, FruitType.RED_APPLE, 140, 3), 1.0);

        Estimate expected = oneIn(estimator, act(ActionType.EAT, FruitType.RED_APPLE, 10, 4), HUNGER);
        assertEquals(3.0 / 4.0, expected.qValue(), TOL, "n = 3 samples of 1.0 over one cell: Q = 3 / (3 + 1)");
        for (double distance : new double[] {0, 10, 75, 150, 500}) {
            for (String drive : new String[] {HUNGER, SLEEP, null}) {
                assertEquals(expected, oneIn(estimator, act(ActionType.EAT, FruitType.RED_APPLE, distance, 9), drive),
                        "distance " + distance + ", drive " + drive);
            }
        }
    }

    @Test
    void recordByTargetAndActionTypeHitsTheSameCellAsTheActionOverload() {
        OperantEstimator estimator = new OperantEstimator(1.0);
        OperantUpdate update = estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.5);
        assertEquals(1.0, update.count(), TOL);
        assertEquals(0.25, update.estimate().qValue(), TOL);
        assertEquals(update.estimate(), one(estimator, act(ActionType.EAT, FruitType.RED_APPLE, 77, 1)));
        assertEquals(0.5 * 2 / 3, estimator.record(act(ActionType.EAT, FruitType.RED_APPLE, 5, 2), 0.5).estimate().qValue(), TOL);
    }

    @Test
    void estimateIgnoresTheDriveAndLeavesItsArgumentsUntouched() {
        OperantEstimator estimator = new OperantEstimator();
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        Action wander = noObject(ActionType.WANDER, 10, 2);
        estimator.record(eat, 1.0);
        List<Action> candidates = new ArrayList<>(List.of(eat, wander));
        double[] driveLevels = {0.1, 0.2, 0.3, 0.4};
        double[] hBefore = driveLevels.clone();
        List<Action> before = List.copyOf(candidates);

        List<Estimate> hungry = estimator.estimate(candidates, driveLevels, HUNGER);
        List<Estimate> sleepy = estimator.estimate(candidates, driveLevels, SLEEP);

        assertTrue(hungry.get(0).qValue() > 0, "the recorded cell is read");
        assertEquals(hungry, sleepy, "the focal drive does not change the answer");
        assertEquals(before, candidates, "the candidate list is not mutated");
        assertArrayEquals(hBefore, driveLevels, "h is not mutated");
    }

    @Test
    void candidateWithoutObjectUsesTheNoneBucketAtAnyDistance() {
        OperantEstimator estimator = new OperantEstimator();
        estimator.record(noObject(ActionType.WANDER, 10, 1), 0.8);
        assertTrue(one(estimator, noObject(ActionType.WANDER, 140, 2)).qValue() > 0, "distance is ignored");
        assertEquals(new Estimate(0, 1, 1), one(estimator, act(ActionType.WANDER, FruitType.RED_APPLE, 10, 3)),
                "an object-bearing WANDER is a different cell");
    }

    @Test
    void noObjectCandidatesDoNotCollideWithObjectCells() {
        OperantEstimator estimator = new OperantEstimator();
        estimator.record(noObject(ActionType.EAT, 10, 1), 0.8);
        assertEquals(new Estimate(0, 1, 1), one(estimator, act(ActionType.EAT, FruitType.RED_APPLE, 10, 2)));
    }

    // ---- estimate: order, size, empty, read-only -------------------------------------------

    @Test
    void estimatePreservesOrderAndSize() {
        OperantEstimator estimator = new OperantEstimator();
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        Action approach = act(ActionType.APPROACH, FruitType.GREEN_APPLE, 10, 2);
        Action wander = noObject(ActionType.WANDER, 10, 3);
        estimator.record(eat, 1.0);
        estimator.record(approach, -1.0);
        estimator.record(wander, 0.25);

        List<Action> candidates = List.of(wander, eat, approach, eat);
        List<Estimate> out = estimator.estimate(candidates, H, HUNGER);
        assertEquals(4, out.size());
        assertEquals(one(estimator, wander), out.get(0));
        assertEquals(one(estimator, eat), out.get(1));
        assertEquals(one(estimator, approach), out.get(2));
        assertEquals(one(estimator, eat), out.get(3));
    }

    @Test
    void estimateOfEmptyListIsEmpty() {
        assertTrue(new OperantEstimator().estimate(List.of(), H, HUNGER).isEmpty());
    }

    @Test
    void estimateResultIsUnmodifiable() {
        List<Estimate> out = new OperantEstimator().estimate(
                List.of(act(ActionType.EAT, FruitType.RED_APPLE, 10, 1)), H, HUNGER);
        assertThrows(UnsupportedOperationException.class, () -> out.add(new Estimate(0, 1, 1)));
    }

    @Test
    void estimateIsReadOnly() {
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        OperantEstimator touched = new OperantEstimator();
        OperantEstimator untouched = new OperantEstimator();
        for (int i = 0; i < 10; i++) {
            one(touched, eat);
            one(touched, act(ActionType.APPROACH, FruitType.GREEN_APPLE, 10, 2));
        }
        for (int i = 0; i < 3; i++) {
            touched.record(eat, 0.4);
            untouched.record(eat, 0.4);
        }
        assertEquals(one(untouched, eat), one(touched, eat));
        assertEquals(new Estimate(0, 1, 1), one(touched, act(ActionType.APPROACH, FruitType.GREEN_APPLE, 10, 2)),
                "estimating an unseen cell does not insert it");
    }

    // ---- record: validation ---------------------------------------------------------------

    @Test
    void recordRejectsNonFiniteValuesAndLeavesTableUnchanged() {
        OperantEstimator estimator = new OperantEstimator();
        Action eat = act(ActionType.EAT, FruitType.RED_APPLE, 10, 1);
        assertThrows(IllegalArgumentException.class, () -> estimator.record(eat, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> estimator.record(eat, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> estimator.record(eat, Double.NEGATIVE_INFINITY));
        assertEquals(new Estimate(0, 1, 1), one(estimator, eat));
    }

    // ---- constructor validation -----------------------------------------------------------

    @Test
    void decayMustBeInZeroOneInclusiveOfOne() {
        for (double bad : new double[] {0.0, -0.1, 1.0001, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new OperantEstimator(bad), "decay " + bad);
        }
        new OperantEstimator(1.0);
        new OperantEstimator(0.5);
    }

    @Test
    void recordAndEstimateRejectNullAction() {
        OperantEstimator estimator = new OperantEstimator();
        assertThrows(IllegalArgumentException.class, () -> estimator.record(null, 1.0));
        assertThrows(IllegalArgumentException.class, () -> estimator.estimate(java.util.Arrays.asList((Action) null), H, HUNGER));
        assertThrows(IllegalArgumentException.class, () -> estimator.estimate(null, H, HUNGER));
    }

    // ---- WelfordTable alone ----------------------------------------------------------------

    @Test
    void welfordTableKeysAreIndependentAndDecayMath() {
        WelfordTable<String> table = new WelfordTable<>(0.5);
        table.observe("a", 1);
        table.observe("a", 3);
        table.observe("b", 10);

        // Hand computation with d = 0.5: after the second observation n = 0.5 * 1 + 1 = 1.5,
        // mean = 1 + 2 / 1.5 = 7/3, M2 = 0.5 * 0 + 2 * (3 - 7/3) = 4/3, so sd = sqrt((4/3) / 0.5) = sqrt(8/3).
        WelfordTable.Stats statsA = table.stats("a");
        assertEquals(1.5, statsA.count(), TOL);
        assertEquals(7.0 / 3.0, statsA.mean(), TOL);
        assertEquals(Math.sqrt(8.0 / 3.0), statsA.sd(), TOL);

        WelfordTable.Stats statsB = table.stats("b");
        assertEquals(1.0, statsB.count(), TOL);
        assertEquals(10.0, statsB.mean(), TOL);
        assertTrue(Double.isNaN(statsB.sd()), "sd undefined for n <= 1");
    }

    @Test
    void welfordTableReadDoesNotInsertAndRejectsBadDecay() {
        WelfordTable<String> table = new WelfordTable<>(1.0);
        WelfordTable.Stats unseen = table.stats("missing");
        assertEquals(0.0, unseen.count(), 0.0);
        assertEquals(0.0, unseen.mean(), 0.0);
        assertEquals(0.0, table.stats("missing").count(), 0.0);
        assertThrows(IllegalArgumentException.class, () -> new WelfordTable<String>(0.0));
        assertThrows(IllegalArgumentException.class, () -> new WelfordTable<String>(1.5));
    }
}
