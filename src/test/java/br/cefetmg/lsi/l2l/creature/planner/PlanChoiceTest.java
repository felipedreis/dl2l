package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Choosing from a search without a model: tie-breaking, beam pruning, the best rollout of a first step, and the kept path. */
class PlanChoiceTest {

    private static CandidateValue value(int rank, double value) {
        return new CandidateValue(rank, ActionType.APPROACH, value);
    }

    private static PlanNode node(double cumulativeValue, int firstStepIndex, PlanNode parent) {
        return new PlanNode(null, cumulativeValue, firstStepIndex, parent, 0, 0);
    }

    @Test
    void theHighestValueIsTakenWithoutDrawingAmongOthers() {
        List<CandidateValue> values = List.of(value(0, 0.1), value(1, 0.3), value(2, 0.2));
        for (long seed = 0; seed < 20; seed++) assertEquals(1, PlanChoice.pickBest(values, new Random(seed)));
    }

    @Test
    void valuesWithinTheToleranceAreTiedAndDrawnBySeed() {
        List<CandidateValue> values = List.of(value(0, 0.5), value(1, 0.5 - PlanChoice.TIE_TOLERANCE / 2), value(2, 0.4), value(3, 0.5));
        Set<Integer> picked = new HashSet<>();
        for (long seed = 0; seed < 50; seed++) picked.add(PlanChoice.pickBest(values, new Random(seed)));
        assertEquals(Set.of(0, 1, 3), picked);
        assertEquals(PlanChoice.pickBest(values, new Random(7L)), PlanChoice.pickBest(values, new Random(7L)), "same seed, same pick");
    }

    @Test
    void theBeamKeepsTheBestContinuationsOfEveryFirstStepInFirstStepOrder() {
        PlanNode low = node(0.1, 0, null), high = node(0.9, 0, null), middle = node(0.5, 0, null);
        PlanNode onlyOfSecond = node(-1.0, 1, null);
        PlanNode tiedEarly = node(0.2, 2, null), tiedLate = node(0.2, 2, null);
        List<PlanNode> kept = RolloutSearch.keepBestContinuations(List.of(onlyOfSecond, low, tiedEarly, high, tiedLate, middle), 3, 2);
        assertEquals(List.of(high, middle, onlyOfSecond, tiedEarly, tiedLate), kept);
        List<PlanNode> beamOne = RolloutSearch.keepBestContinuations(List.of(tiedEarly, tiedLate), 3, 1);
        assertEquals(1, beamOne.size());
        assertSame(tiedEarly, beamOne.get(0), "equal totals: the earlier-expanded one is kept");
    }

    @Test
    void theBestLeafIsTheEarliestHighestOfItsFirstStep() {
        PlanNode first = node(0.4, 1, null), second = node(0.4, 1, null), other = node(0.9, 0, null);
        assertSame(first, PlanChoice.bestLeaf(List.of(other, first, second), 1));
    }

    @Test
    void theKeptPlanHoldsTheStepsAfterTheFirstWithTheSceneExpectedBeforeEach() {
        List<Perception> scene = List.of(new Perception(FruitType.RED_APPLE, new SequentialId(1L), 80, 0.0),
                new Perception(PlantType.CACTUS, new SequentialId(2L), 60, 1.0));
        SceneState observed = SceneState.observed(scene, new double[]{1, 0, 0, 0}, 5, new SceneHistory(), 1);
        PlanNode start = PlanNode.start(observed);
        SceneState afterFirst = observed.copy(), afterSecond = observed.copy(), afterThird = observed.copy();
        int approach = SceneEncoding.actionIndex(ActionType.APPROACH), avoid = SceneEncoding.actionIndex(ActionType.AVOID);
        PlanNode firstStep = new PlanNode(afterFirst, 0.1, 0, start, 0, approach);
        PlanNode secondStep = new PlanNode(afterSecond, 0.2, 0, firstStep, 1, avoid);
        PlanNode thirdStep = new PlanNode(afterThird, 0.3, 0, secondStep, 0, approach);
        assertEquals(List.of(firstStep, secondStep, thirdStep), PlanChoice.pathTo(thirdStep));
        KeptPlan kept = new KeptPlan();
        kept.replace(start, thirdStep);
        assertSame(observed, kept.start());
        assertEquals(new PlanStep(ActionType.AVOID, new SequentialId(2L), afterFirst), kept.next());
        kept.advance();
        assertEquals(new PlanStep(ActionType.APPROACH, new SequentialId(1L), afterSecond), kept.next());
        kept.advance();
        assertTrue(kept.isEmpty());
        kept.replace(start, start);
        assertTrue(kept.isEmpty(), "a one-step plan keeps nothing");
        assertFalse(PlanChoice.pathTo(firstStep).isEmpty());
    }
}
