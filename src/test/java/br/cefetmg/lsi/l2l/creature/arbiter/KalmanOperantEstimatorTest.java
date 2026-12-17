package br.cefetmg.lsi.l2l.creature.arbiter;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link KalmanOperantEstimator}: the update equations by hand, the pooled prior, abstention and the per-object clock. */
class KalmanOperantEstimatorTest {

    private static final double TAU2 = 1e-3;
    private static final double S2_0 = 0.01;
    /** The default pooled-variance floor for S2_0: 16 prior variances. */
    private static final double POOL_FLOOR = 16 * S2_0;
    private static final double TOL = 1e-9;
    private static final double[] H = {0, 0, 0, 0};

    /** Decay 1 and a floor far below the numbers used, so the hand values hold exactly. */
    private static KalmanOperantEstimator estimator() {
        return new KalmanOperantEstimator(TAU2, S2_0, 1e-4, 1.0);
    }

    private static Action act(ActionType type, WorldObjectType obj) {
        return new Action(type, new Perception(obj, new SequentialId(1), 10, 0));
    }

    private static Estimate of(KalmanOperantEstimator estimator, ActionType type, WorldObjectType obj) {
        return estimator.estimate(List.of(act(type, obj)), H, null).get(0);
    }

    @Test
    void anActionNeverTriedOnAnythingAbstains() {
        KalmanOperantEstimator estimator = estimator();
        Estimate est = of(estimator, ActionType.EAT, FruitType.RED_APPLE);
        assertTrue(est.abstains());
        assertEquals(Estimate.Basis.ABSTAIN, est.basis());
    }

    @Test
    void theFirstOutcomeOfAnAbstainingCellIsTheValueWithTheOutcomeSpreadAsUncertainty() {
        KalmanOperantEstimator estimator = estimator();
        OperantUpdate update = estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);
        assertTrue(update.prior().abstains(), "it predicted nothing before");
        assertEquals(0.3, update.estimate().qValue(), TOL);
        assertEquals(Math.sqrt(S2_0), update.estimate().se(), TOL);
        assertEquals(Estimate.Basis.OBSERVED, update.estimate().basis());
    }

    @Test
    void theSecondOutcomeFollowsTheKalmanEquationsByHand() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);          // m = 0.3, P = 0.01
        OperantUpdate update = estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.1);
        // P += tau2 -> 0.011; s2 = prior 0.01 (one observation); k = 0.011 / 0.021; m = 0.3 + k (0.1 - 0.3); P = 0.011 (1 - k)
        double gain = 0.011 / 0.021;
        assertEquals(0.3 + gain * (0.1 - 0.3), update.estimate().qValue(), TOL);
        assertEquals(Math.sqrt(0.011 * (1 - gain)), update.estimate().se(), TOL);
        assertEquals(0.3, update.prior().qValue(), TOL, "the prior is what the cell predicted for this outcome");
    }

    @Test
    void anUntriedCellStartsFromWhatTheSameActionDidOnOtherObjects() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);
        Estimate pooled = of(estimator, ActionType.EAT, FruitType.GREEN_APPLE);
        assertEquals(Estimate.Basis.POOLED_PRIOR, pooled.basis());
        assertEquals(0.3, pooled.qValue(), TOL);
        // One other cell: no between-object spread, so the variance is the pooled floor plus one drift step.
        assertEquals(Math.sqrt(POOL_FLOOR + TAU2), pooled.se(), TOL);
        assertEquals(Math.sqrt(S2_0), pooled.sigma(), TOL);
    }

    @Test
    void thePooledVarianceGrowsWithTheSpreadBetweenObjects() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.5);          // m = 0.5
        estimator.record(FruitType.GREEN_APPLE, ActionType.EAT, -0.3);       // starts from the pool (0.5, P = floor + tau2), then the gain
        double gain = (POOL_FLOOR + TAU2) / (POOL_FLOOR + TAU2 + S2_0);
        double green = 0.5 + gain * (-0.3 - 0.5);
        double mean = (0.5 + green) / 2;
        double between = (Math.pow(0.5 - mean, 2) + Math.pow(green - mean, 2)) / 1;
        Estimate pooled = of(estimator, ActionType.EAT, br.cefetmg.lsi.l2l.world.PlantType.CACTUS);
        assertEquals(mean, pooled.qValue(), TOL);
        assertEquals(Math.sqrt(Math.max(between, POOL_FLOOR) + TAU2), pooled.se(), TOL);
    }

    @Test
    void anOutcomeOnTheObjectAgesTheOtherCellsOfThatObjectOnly() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.TOUCH, 0.1);
        estimator.record(FruitType.GREEN_APPLE, ActionType.TOUCH, 0.1);
        double red0 = Math.pow(of(estimator, ActionType.TOUCH, FruitType.RED_APPLE).se(), 2);
        double green0 = Math.pow(of(estimator, ActionType.TOUCH, FruitType.GREEN_APPLE).se(), 2);
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);   // two outcomes on RED_APPLE by another action
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);
        // RED_APPLE/TOUCH aged by exactly two drift steps; GREEN_APPLE/TOUCH, on another object, did not age.
        assertEquals(red0 + 2 * TAU2, Math.pow(of(estimator, ActionType.TOUCH, FruitType.RED_APPLE).se(), 2), TOL);
        assertEquals(green0, Math.pow(of(estimator, ActionType.TOUCH, FruitType.GREEN_APPLE).se(), 2), TOL);
    }

    @Test
    void uncertaintyGrowsWhenACellIsNotObservedWhileItsObjectKeepsYieldingOutcomes() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.TOUCH, 0.1);
        double se0 = of(estimator, ActionType.TOUCH, FruitType.RED_APPLE).se();
        for (int i = 0; i < 50; i++) {
            estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);
        }
        assertTrue(of(estimator, ActionType.TOUCH, FruitType.RED_APPLE).se() > se0, "a stale cell must be less sure, not more");
    }

    @Test
    void theGainConvergesToTheSteadyStateTheTauChoiceTargets() {
        // tau2 = k*^2 s2 / (1 - k*) gives a steady-state gain k*: here s2 = 0.01 and tau2 = 8e-4 -> k* = 0.25.
        KalmanOperantEstimator estimator = new KalmanOperantEstimator(8e-4, 0.01, 1e-4, 1.0);
        double previous = 0.0;
        double gain = 0.0;
        for (int i = 0; i < 400; i++) {
            double before = of(estimator, ActionType.EAT, FruitType.RED_APPLE).abstains() ? 0.0 : of(estimator, ActionType.EAT, FruitType.RED_APPLE).qValue();
            double sample = (i % 2 == 0) ? 0.2 : 0.4;   // spread 0.01 once the Welford estimate settles
            OperantUpdate update = estimator.record(FruitType.RED_APPLE, ActionType.EAT, sample);
            if (i > 300) {
                gain = (update.estimate().qValue() - before) / (sample - before);
            }
            previous = update.estimate().qValue();
        }
        assertTrue(gain > 0.15 && gain < 0.35, "steady-state gain should be near 0.25, was " + gain);
        assertTrue(previous > 0.2 && previous < 0.4);
    }

    @Test
    void aWorseOutcomeLowersTheValueAndAGoodOneRaisesIt() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.2);
        double up = estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.4).estimate().qValue();
        double down = estimator.record(FruitType.RED_APPLE, ActionType.EAT, -0.4).estimate().qValue();
        assertTrue(up > 0.2 && down < up);
    }

    @Test
    void approachAndTheCreatureItselfAbstainWithNoSpecialCase() {
        KalmanOperantEstimator estimator = estimator();
        estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);   // Valuation records only outcomes on fruit and plants
        assertTrue(of(estimator, ActionType.APPROACH, FruitType.RED_APPLE).abstains());
        assertTrue(of(estimator, ActionType.WANDER, null).abstains());
        assertTrue(of(estimator, ActionType.SLEEP, null).abstains());
    }

    @Test
    void theSpreadNeverReachesZeroSoTheSeStaysStrictlyPositive() {
        KalmanOperantEstimator estimator = new KalmanOperantEstimator(TAU2, S2_0, 0.05 * 0.05, 1.0);
        for (int i = 0; i < 200; i++) {
            estimator.record(FruitType.RED_APPLE, ActionType.EAT, 0.3);   // constant outcomes: zero sample spread
        }
        Estimate est = of(estimator, ActionType.EAT, FruitType.RED_APPLE);
        assertTrue(est.se() > 0 && est.sigma() >= 0.05 - 1e-12);
    }

    @Test
    void invalidInputIsRejectedAndTheTableIsUnchanged() {
        KalmanOperantEstimator estimator = estimator();
        assertThrows(IllegalArgumentException.class, () -> estimator.record(FruitType.RED_APPLE, null, 0.1));
        assertThrows(IllegalArgumentException.class, () -> estimator.record(FruitType.RED_APPLE, ActionType.EAT, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> estimator.record(FruitType.RED_APPLE, ActionType.EAT, Double.POSITIVE_INFINITY));
        assertTrue(of(estimator, ActionType.EAT, FruitType.RED_APPLE).abstains());
        assertThrows(IllegalArgumentException.class, () -> new KalmanOperantEstimator(0, S2_0, 1e-4, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new KalmanOperantEstimator(TAU2, S2_0, 1e-4, 1.5));
    }
}
