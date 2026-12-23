package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelScales;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The plan-keeping rule without a model: the correlation, the mismatch and error fallbacks, a gone target and an unavailable act. */
class PlanValidityTest {

    private static final SceneModelScales UNIT_SCALES = new SceneModelScales(new double[]{1, 1, 1, 1}, new double[]{1, 1, 1});
    private static final double[] LEVELS = {1.0, 0.5, 0.0, 0.2};

    private static double correlation(double[] first, double[] second) {
        return PredictionComparison.correlation(first, second, first.length);
    }

    @Test
    void correlationIsPearsonAndUndefinedWithoutVariation() {
        assertEquals(1.0, correlation(new double[]{1, 2, 3}, new double[]{2, 4, 6}), 1e-12);
        assertEquals(-1.0, correlation(new double[]{1, 2, 3}, new double[]{3, 2, 1}), 1e-12);
        assertTrue(Double.isNaN(correlation(new double[]{0, 0}, new double[]{0, 1})), "no variation: undefined");
    }

    @Test
    void correlationAtOrBelowTheSettingIsAMismatch() {
        assertEquals(PlanReason.MISMATCH, PlanValidity.dropReason(new PredictionMatch(0.0, 0.1, 5.0), 0.0));
        assertEquals(PlanReason.MISMATCH, PlanValidity.dropReason(new PredictionMatch(0.4, 0.1, 5.0), 0.5));
        assertNull(PlanValidity.dropReason(new PredictionMatch(0.01, 50.0, 0.0), 0.0), "a positive correlation holds whatever the error");
    }

    @Test
    void undefinedCorrelationKeepsThePlanWhileItsErrorIsBelowOneOrBelowStill() {
        assertNull(PlanValidity.dropReason(new PredictionMatch(Double.NaN, 0.9, 0.0), 0.0));
        assertNull(PlanValidity.dropReason(new PredictionMatch(Double.NaN, 3.0, 4.0), 0.0));
        assertEquals(PlanReason.ERROR_VS_STILL, PlanValidity.dropReason(new PredictionMatch(Double.NaN, 1.0, 1.0), 0.0));
        assertEquals(PlanReason.ERROR_VS_STILL, PlanValidity.dropReason(new PredictionMatch(Double.NaN, 2.0, 0.5), 0.0));
    }

    private static Perception apple(long key, double distance) {
        return new Perception(FruitType.RED_APPLE, new SequentialId(key), distance, 0.0);
    }

    private static List<Action> possibleFor(List<Perception> scene) {
        return scene.stream().flatMap(perception -> FullAppraisal.actionsForPerception(perception).stream()).toList();
    }

    @Test
    void aStepFailsWhenItsTargetIsGoneOrItsActIsNotAllowed() {
        List<Perception> before = List.of(apple(1L, 80));
        SceneState start = SceneState.observed(before, LEVELS, 10, new SceneHistory(), 1);
        PlanStep approach = new PlanStep(ActionType.APPROACH, new SequentialId(1L), start);
        List<Perception> gone = List.of(apple(2L, 80));
        PlanValidity.Check goneCheck = PlanValidity.check(approach, start, gone, LEVELS, possibleFor(gone), UNIT_SCALES, 0.0);
        assertEquals(PlanReason.TARGET_GONE, goneCheck.dropReason());
        assertEquals(-1, goneCheck.targetRank());
        assertTrue(Double.isNaN(goneCheck.match().correlation()));
        PlanStep eat = new PlanStep(ActionType.EAT, new SequentialId(1L), start);   // EAT needs contact, the apple is 80 away
        PlanValidity.Check eatCheck = PlanValidity.check(eat, start, before, LEVELS, possibleFor(before), UNIT_SCALES, 0.0);
        assertEquals(PlanReason.ACT_UNAVAILABLE, eatCheck.dropReason());
        assertEquals(0, eatCheck.targetRank());
    }

    @Test
    void anUnchangedSceneAsPredictedHoldsThroughTheErrorFallback() {
        List<Perception> scene = List.of(apple(1L, 80), apple(2L, 40));
        SceneState start = SceneState.observed(scene, LEVELS, 10, new SceneHistory(), 1);
        PlanStep approach = new PlanStep(ActionType.APPROACH, new SequentialId(2L), start);
        PlanValidity.Check check = PlanValidity.check(approach, start, scene, LEVELS, possibleFor(scene), UNIT_SCALES, 0.0);
        assertTrue(check.holds());
        assertEquals(1, check.targetRank());
        assertTrue(Double.isNaN(check.match().correlation()), "nothing changed: no variation");
        assertEquals(0.0, check.match().planError());
        assertEquals(0.0, check.match().stillError());
    }
}
