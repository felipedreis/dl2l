package br.cefetmg.lsi.l2l.creature.arbiter;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.Arbiter.Controller;
import br.cefetmg.lsi.l2l.creature.arbiter.Arbiter.ControllerType;
import br.cefetmg.lsi.l2l.creature.arbiter.Arbiter.Params;
import br.cefetmg.lsi.l2l.creature.arbiter.ArbitrationDecision.ExplorationSource;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The arbiter core against real {@link OperantEstimator}s trained through {@code record}. Where the
 * decisiveness is checked by hand, the cells hold one observation each: then Q = value / 2 and
 * SE = 1 / sqrt(2) for every candidate, so the expected numbers are closed-form.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ArbiterTest {


    private static final String HUNGER = "hunger";
    private static final double[] H = {0.0, 0.0, 0.0, 0.0};
    private static final double TOL = 1e-5;
    private static final Perception PERCEPTION = new Perception(FruitType.RED_APPLE, new SequentialId(1), 10, 0);

    private static Action on(ActionType type) {
        return new Action(type, PERCEPTION);
    }

    private static double[] repeat(double value, int times) {
        double[] out = new double[times];
        java.util.Arrays.fill(out, value);
        return out;
    }

    /** An estimator whose cells hold the given values; the decay is 1, so nothing is forgotten. */
    private static OperantEstimator trained(Map<ActionType, double[]> values) {
        OperantEstimator estimator = new OperantEstimator(1.0);
        values.forEach((type, vs) -> {
            for (double v : vs) {
                estimator.record(on(type), v);
            }
        });
        return estimator;
    }

    private static Controller operant(OperantEstimator estimator) {
        return new Controller(ControllerType.OPERANT, estimator);
    }

    // ---- 1. Decisiveness, hand-computed ---------------------------------------------------

    @Test
    void decisivenessIsPhiOfTheGapOverTheRootSumOfSquaredSes() {
        // Q = (1, 0), SE = (1, 1): Phi(1 / sqrt(2)) = 0.76025.
        assertEquals(0.76025, Arbiter.decisiveness(List.of(new Estimate(1, 1, 1), new Estimate(0, 1, 1))), 1e-5);
    }

    @Test
    void decisivenessUsesOnlyTheSesOfTheTwoHighestQ() {
        // The third candidate has the largest SE but the lowest Q, so it does not enter the formula.
        List<Estimate> ordered = List.of(new Estimate(1, 1, 1), new Estimate(0, 1, 1), new Estimate(-0.5, 5, 1));
        assertEquals(0.76025, Arbiter.decisiveness(ordered), 1e-5);
    }

    @Test
    void decisivenessDoesNotDependOnCandidateOrder() {
        List<Estimate> shuffled = List.of(new Estimate(-0.5, 5, 1), new Estimate(0, 1, 1), new Estimate(1, 1, 1));
        assertEquals(Arbiter.decisiveness(List.of(new Estimate(1, 1, 1), new Estimate(0, 1, 1), new Estimate(-0.5, 5, 1))),
                Arbiter.decisiveness(shuffled), 0.0);
    }

    @Test
    void equalQGivesOneHalf() {
        assertEquals(0.5, Arbiter.decisiveness(List.of(new Estimate(1, 1, 1), new Estimate(1, 2, 1))), 0.0);
    }

    @Test
    void oneCandidateGivesOne() {
        assertEquals(1.0, Arbiter.decisiveness(List.of(new Estimate(0.3, 1, 1))), 0.0);
    }

    @Test
    void zeroSesWithAGapGiveOne() {
        assertEquals(1.0, Arbiter.decisiveness(List.of(new Estimate(1, 0, 0), new Estimate(0, 0, 0))), 0.0);
    }

    @Test
    void decisivenessRejectsAnEmptyList() {
        assertThrows(IllegalArgumentException.class, () -> Arbiter.decisiveness(List.of()));
    }

    // ---- 2. Stopping rule, two real controllers --------------------------------------------

    @Test
    void aClearWinnerStopsTheConsultationAtTheFirstController() {
        OperantEstimator firstEstimator = trained(Map.of(ActionType.EAT, repeat(2.0, 20), ActionType.AVOID, repeat(0.0, 20)));
        OperantEstimator secondEstimator = new OperantEstimator(1.0);
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));

        ArbitrationDecision decision = new Arbiter(List.of(operant(firstEstimator), new Controller(ControllerType.EPISODIC, secondEstimator)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);

        assertEquals(List.of(ControllerType.OPERANT), consulted(decision));
        assertEquals(ControllerType.OPERANT, decision.decidingController());
        assertTrue(decision.consultations().get(0).conf() > 0.999, "a clear winner is near-certain");
    }

    @Test
    void anUntrainedFirstControllerDoesNotStopTheConsultation() {
        OperantEstimator firstEstimator = new OperantEstimator(1.0);
        OperantEstimator secondEstimator = trained(Map.of(ActionType.EAT, repeat(2.0, 20), ActionType.AVOID, repeat(0.0, 20)));
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));

        ArbitrationDecision decision = new Arbiter(List.of(new Controller(ControllerType.EPISODIC, firstEstimator), operant(secondEstimator)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);

        assertEquals(List.of(ControllerType.EPISODIC, ControllerType.OPERANT), consulted(decision));
        assertEquals(ControllerType.OPERANT, decision.decidingController());
    }

    @Test
    void twoUntrainedControllersTieAndTheCheaperOneDecides() {
        OperantEstimator firstEstimator = new OperantEstimator(1.0);
        OperantEstimator secondEstimator = new OperantEstimator(1.0);
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));

        ArbitrationDecision decision = new Arbiter(List.of(new Controller(ControllerType.EPISODIC, firstEstimator), operant(secondEstimator)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);

        assertEquals(List.of(ControllerType.EPISODIC, ControllerType.OPERANT), consulted(decision));
        assertEquals(ControllerType.EPISODIC, decision.decidingController(), "conf tie: strict > keeps the cheaper");
    }

    @Test
    void theThresholdIsInclusive() {
        // EAT observed once at 2.0: Q = 1, SE = 1/sqrt(2). AVOID is unseen: Q = 0, SE = 1.
        // conf = Phi(1 / sqrt(1/2 + 1)) = Phi(0.8165) = 0.7929, just below the default 0.8.
        OperantEstimator firstEstimator = trained(Map.of(ActionType.EAT, new double[] {2.0}));
        OperantEstimator secondEstimator = trained(Map.of(ActionType.EAT, new double[] {0.0}));
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));
        double conf = Arbiter.decisiveness(firstEstimator.estimate(cands, H, HUNGER));
        assertTrue(conf < 0.8, "the fixture sits just under the default threshold: " + conf);

        ArbitrationDecision atTheThreshold = new Arbiter(
                List.of(operant(firstEstimator), new Controller(ControllerType.EPISODIC, secondEstimator)),
                new Params(conf, 0.03, 1.0), new Random(1)).decide(cands, H, HUNGER);
        assertEquals(List.of(ControllerType.OPERANT), consulted(atTheThreshold), "conf == theta stops (>=)");

        ArbitrationDecision belowIt = new Arbiter(
                List.of(operant(firstEstimator), new Controller(ControllerType.EPISODIC, secondEstimator)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);
        assertEquals(List.of(ControllerType.OPERANT, ControllerType.EPISODIC), consulted(belowIt),
                "conf below 0.8 keeps consulting");
    }

    // ---- 3. Most decisive when none reaches theta ------------------------------------------

    @Test
    void theMostDecisiveConsultedControllerDecidesWhenNoneReachesTheta() {
        // A: EAT Q = 0.25, AVOID Q = 0, SE = 1/sqrt(2): conf = Phi(0.25) = 0.5987.
        OperantEstimator firstEstimator = trained(Map.of(ActionType.EAT, new double[] {0.5}, ActionType.AVOID, new double[] {0.0}));
        // B: EAT Q = 0.525, AVOID Q = 0: conf = Phi(0.525) = 0.7002.
        OperantEstimator secondEstimator = trained(Map.of(ActionType.EAT, new double[] {1.05}, ActionType.AVOID, new double[] {0.0}));
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));

        ArbitrationDecision decision = new Arbiter(List.of(operant(firstEstimator), new Controller(ControllerType.EPISODIC, secondEstimator)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);

        assertEquals(List.of(ControllerType.OPERANT, ControllerType.EPISODIC), consulted(decision));
        assertEquals(0.5987, decision.consultations().get(0).conf(), 1e-4);
        assertEquals(0.7002, decision.consultations().get(1).conf(), 1e-4);
        assertEquals(ControllerType.EPISODIC, decision.decidingController());

        List<Estimate> bEstimates = secondEstimator.estimate(cands, H, HUNGER);
        assertEquals(bEstimates.get(decision.chosenIndex()), decision.chosenEstimate(), "the drawn estimates are B's");
        assertEquals(bEstimates.get(1), decision.runnerUpEstimate(), "the runner-up is AVOID, the second-highest Q of B");
    }

    // ---- 4. Thompson draw, seeded and exact ------------------------------------------------

    private static final OperantEstimator THREE = trained(Map.of(
            ActionType.EAT, new double[] {1.0},
            ActionType.AVOID, new double[] {0.2}));
    private static final List<Action> THREE_CANDIDATES =
            List.of(on(ActionType.EAT), on(ActionType.AVOID), on(ActionType.APPROACH));

    /** The first seed whose first uniform is at or above {@code below} (or below it, when {@code below} is false). */
    private static long seedWhoseFirstUniformIs(boolean below, double threshold) {
        for (long s = 1; ; s++) {
            if ((new Random(s).nextDouble() < threshold) == below) {
                return s;
            }
        }
    }

    @Test
    void thompsonDrawMatchesTheHandComputedArgmaxForTheSeed() {
        long seed = seedWhoseFirstUniformIs(false, 0.03);
        List<Estimate> est = THREE.estimate(THREE_CANDIDATES, H, HUNGER);

        Random replay = new Random(seed);
        replay.nextDouble();
        int expected = 0;
        double best = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < est.size(); i++) {
            double draw = est.get(i).qValue() + 1.0 * est.get(i).se() * replay.nextGaussian();
            if (draw > best) {
                best = draw;
                expected = i;
            }
        }

        ArbitrationDecision decision = new Arbiter(List.of(operant(THREE)), Params.defaults(), new Random(seed))
                .decide(THREE_CANDIDATES, H, HUNGER);
        assertEquals(expected, decision.chosenIndex());
        assertEquals(expected == 0 ? ExplorationSource.GREEDY : ExplorationSource.THOMPSON, decision.source());
    }

    @Test
    void theFloorPicksByNextIntWhenItFires() {
        long seed = seedWhoseFirstUniformIs(true, 0.03);
        Random replay = new Random(seed);
        replay.nextDouble();
        int expected = replay.nextInt(THREE_CANDIDATES.size());

        ArbitrationDecision decision = new Arbiter(List.of(operant(THREE)), Params.defaults(), new Random(seed))
                .decide(THREE_CANDIDATES, H, HUNGER);
        assertEquals(ExplorationSource.EPSILON, decision.source());
        assertEquals(expected, decision.chosenIndex());
    }

    // ---- 5. Same seed, same sequence -------------------------------------------------------

    @Test
    void sameSeedGivesTheSameSequenceOfChoices() {
        List<Integer> first = choices(42, 1000);
        List<Integer> second = choices(42, 1000);
        assertEquals(first, second);
        assertTrue(first.stream().distinct().count() > 1, "the sequence is not degenerate");
    }

    private static List<Integer> choices(long seed, int count) {
        Arbiter arbiter = new Arbiter(List.of(operant(THREE)), Params.defaults(), new Random(seed));
        List<Integer> out = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(arbiter.decide(THREE_CANDIDATES, H, HUNGER).chosenIndex());
        }
        return out;
    }

    // ---- 6. Distribution -------------------------------------------------------------------

    private static final OperantEstimator TWO = trained(Map.of(
            ActionType.EAT, new double[] {1.0},
            ActionType.AVOID, new double[] {0.0}));
    private static final List<Action> TWO_CANDIDATES = List.of(on(ActionType.EAT), on(ActionType.AVOID));
    private static final int DRAWS = 20_000;

    @Test
    void firstCandidateShareMatchesPhiOfTheGapOverSeTimesRootTwo() {
        // Q = (0.5, 0), SE = (1/sqrt(2), 1/sqrt(2)): P(first) = Phi(0.5 / (1/sqrt(2) * sqrt(2))) = Phi(0.5).
        double expectedShare = 0.691462;
        int first = 0;
        Arbiter arbiter = new Arbiter(List.of(operant(TWO)), new Params(0.8, 0.0, 1.0), new Random(7));
        for (int i = 0; i < DRAWS; i++) {
            if (arbiter.decide(TWO_CANDIDATES, H, HUNGER).chosenIndex() == 0) {
                first++;
            }
        }
        double bound = 4 * Math.sqrt(expectedShare * (1 - expectedShare) / DRAWS);
        assertEquals(expectedShare, (double) first / DRAWS, bound);
    }

    @Test
    void tauZeroIsPureGreedy() {
        Arbiter arbiter = new Arbiter(List.of(operant(TWO)), new Params(0.8, 0.0, 0.0), new Random(7));
        for (int i = 0; i < 20; i++) {
            ArbitrationDecision decision = arbiter.decide(TWO_CANDIDATES, H, HUNGER);
            assertEquals(0, decision.chosenIndex());
            assertEquals(ExplorationSource.GREEDY, decision.source());
        }
    }

    @Test
    void epsilonOneChoosesEachOfFourCandidatesAboutAQuarterOfTheTime() {
        List<Action> four = List.of(on(ActionType.EAT), on(ActionType.AVOID),
                on(ActionType.APPROACH), on(ActionType.OBSERVE));
        Arbiter arbiter = new Arbiter(List.of(operant(new OperantEstimator(1.0))),
                new Params(0.8, 1.0, 1.0), new Random(7));
        int[] counts = new int[4];
        for (int i = 0; i < DRAWS; i++) {
            ArbitrationDecision decision = arbiter.decide(four, H, HUNGER);
            assertEquals(ExplorationSource.EPSILON, decision.source());
            counts[decision.chosenIndex()]++;
        }
        double expectedShare = 0.25;
        double bound = 4 * Math.sqrt(expectedShare * (1 - expectedShare) / DRAWS);
        for (int c : counts) {
            assertEquals(expectedShare, (double) c / DRAWS, bound);
        }
    }

    @Test
    void defaultEpsilonFiresAboutThreePercentOfTheTime() {
        Arbiter arbiter = new Arbiter(List.of(operant(TWO)), Params.defaults(), new Random(7));
        int floor = 0;
        for (int i = 0; i < DRAWS; i++) {
            if (arbiter.decide(TWO_CANDIDATES, H, HUNGER).source() == ExplorationSource.EPSILON) {
                floor++;
            }
        }
        double expectedShare = 0.03;
        assertEquals(expectedShare, (double) floor / DRAWS, 4 * Math.sqrt(expectedShare * (1 - expectedShare) / DRAWS));
    }

    // ---- 7. Single candidate ---------------------------------------------------------------

    @Test
    void aSingleCandidateIsReturnedWithoutConsumingRandomNumbers() {
        Random random = new Random(9);
        Arbiter arbiter = new Arbiter(List.of(operant(TWO)), Params.defaults(), random);
        List<Action> one = List.of(on(ActionType.EAT));

        ArbitrationDecision decision = arbiter.decide(one, H, HUNGER);

        assertEquals(ExplorationSource.SINGLE, decision.source());
        assertEquals(0, decision.chosenIndex());
        assertNull(decision.runnerUpEstimate());
        assertEquals(TWO.estimate(one, H, HUNGER).get(0), decision.chosenEstimate(), "its Q is still known");
        assertEquals(new Random(9).nextDouble(), random.nextDouble(), 0.0, "the stream was not advanced");
    }

    // ---- 8. Telemetry (#105): labels on ties, best and runner-up, per-controller estimates ---

    @Test
    void anUntrainedEstimatorMakesEveryPickGreedyBecauseEveryCandidateIsTied() {
        // Every cell is Estimate(0, 1, 1): any candidate is as good as the best, so no pick is THOMPSON.
        // The spread of the picks is not asserted: it is luck, and it is measured by the p105 check run.
        List<Action> four = List.of(on(ActionType.EAT), on(ActionType.AVOID),
                on(ActionType.APPROACH), on(ActionType.OBSERVE));
        Arbiter arbiter = new Arbiter(List.of(operant(new OperantEstimator(1.0))),
                new Params(0.8, 0.0, 1.0), new Random(3));
        for (int i = 0; i < 200; i++) {
            ArbitrationDecision decision = arbiter.decide(four, H, HUNGER);
            assertEquals(ExplorationSource.GREEDY, decision.source());
            assertEquals(4, decision.nTiedAtMax());
        }
    }

    @Test
    void aPickIsGreedyExactlyWhenItsQIsTheHighestAndTheLabelFollowsFromThatRule() {
        // Q = (0.5, 0) with a unique best. The label is a pure function of the chosen Q and the best Q, so it is
        // checked on every pick of a fixed stream. The THOMPSON share is not asserted here (it is a statistical
        // property, measured by the p105 check run).
        Arbiter arbiter = new Arbiter(List.of(operant(TWO)), new Params(0.8, 0.0, 1.0), new Random(11));
        int thompson = 0;
        int greedy = 0;
        for (int i = 0; i < 200; i++) {
            ArbitrationDecision decision = arbiter.decide(TWO_CANDIDATES, H, HUNGER);
            boolean below = decision.chosenEstimate().qValue() < decision.bestEstimate().qValue();
            assertEquals(below ? ExplorationSource.THOMPSON : ExplorationSource.GREEDY, decision.source());
            assertEquals(1, decision.nTiedAtMax());
            if (below) {
                thompson++;
            } else {
                greedy++;
            }
        }
        // The fixed stream (seed 11) contains both kinds of pick, so the rule above was exercised on both branches.
        assertTrue(thompson > 0 && greedy > 0, "seed 11 must give both a THOMPSON and a GREEDY pick");
    }

    @Test
    void theChoiceSequenceIsTheDocumentedDrawOrderAndDoesNotDependOnTheLabel() {
        // Replays the stream by hand in the order the class documents. The label fix must leave this unchanged.
        long seed = 104L;
        List<Estimate> est = THREE.estimate(THREE_CANDIDATES, H, HUNGER);
        Random replay = new Random(seed);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            if (replay.nextDouble() < 0.03) {
                expected.add(replay.nextInt(THREE_CANDIDATES.size()));
                continue;
            }
            int pick = 0;
            double bestDraw = Double.NEGATIVE_INFINITY;
            for (int j = 0; j < est.size(); j++) {
                double draw = est.get(j).qValue() + est.get(j).se() * replay.nextGaussian();
                if (draw > bestDraw) {
                    bestDraw = draw;
                    pick = j;
                }
            }
            expected.add(pick);
        }
        assertEquals(expected, choices(seed, 1_000));
    }

    @Test
    void bestAndRunnerUpAreTheTwoHighestQAndAreDistinctFromTheChosenWhenTheDrawMissesTheBest() {
        OperantEstimator estimator = trained(Map.of(
                ActionType.EAT, new double[] {0.4},        // Q = 0.2
                ActionType.AVOID, new double[] {2.0},      // Q = 1.0
                ActionType.APPROACH, new double[] {1.0})); // Q = 0.5
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID), on(ActionType.APPROACH));
        List<Estimate> est = estimator.estimate(cands, H, HUNGER);
        assertEquals(0.2, est.get(0).qValue(), TOL);
        // Seed 7 was found once (a scan outside the test) to draw the lowest-Q candidate: chosen, best and runner-up
        // all differ. The assertions check that outcome, so a change of the draw order fails here, not silently.
        ArbitrationDecision decision = new Arbiter(List.of(operant(estimator)), new Params(0.8, 0.0, 1.0), new Random(7L))
                .decide(cands, H, HUNGER);
        assertEquals(0, decision.chosenIndex(), "seed 7 draws the lowest-Q candidate");
        assertEquals(est.get(0), decision.chosenEstimate());
        assertEquals(est.get(1), decision.bestEstimate());
        assertEquals(est.get(2), decision.runnerUpEstimate());
        assertEquals(ExplorationSource.THOMPSON, decision.source());
    }

    @Test
    void aSingleCandidateIsItsOwnBestWithNoRunnerUpAndNoTie() {
        ArbitrationDecision decision = new Arbiter(List.of(operant(TWO)), Params.defaults(), new Random(9))
                .decide(List.of(on(ActionType.EAT)), H, HUNGER);
        assertEquals(decision.chosenEstimate(), decision.bestEstimate());
        assertNull(decision.runnerUpEstimate());
        assertEquals(1, decision.nTiedAtMax());
    }

    @Test
    void eachConsultationCarriesTheEstimatesOfItsOwnController() {
        OperantEstimator decisive = trained(Map.of(ActionType.EAT, repeat(2.0, 20), ActionType.AVOID, repeat(0.0, 20)));
        OperantEstimator untrained = new OperantEstimator(1.0);
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));

        ArbitrationDecision decision = new Arbiter(
                List.of(new Controller(ControllerType.EPISODIC, untrained), operant(decisive)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);

        assertEquals(List.of(ControllerType.EPISODIC, ControllerType.OPERANT), consulted(decision));
        assertEquals(untrained.estimate(cands, H, HUNGER), decision.consultations().get(0).estimates());
        assertEquals(decisive.estimate(cands, H, HUNGER), decision.consultations().get(1).estimates());
        assertEquals(ControllerType.OPERANT, decision.decidingController());
    }

    @Test
    void mostExpensiveAffordableIsTheLastWiredControllerEvenWhenItIsNeverConsulted() {
        OperantEstimator decisive = trained(Map.of(ActionType.EAT, repeat(2.0, 20), ActionType.AVOID, repeat(0.0, 20)));
        OperantEstimator other = new OperantEstimator(1.0);
        List<Action> cands = List.of(on(ActionType.EAT), on(ActionType.AVOID));

        ArbitrationDecision decision = new Arbiter(List.of(operant(decisive), new Controller(ControllerType.EPISODIC, other)),
                Params.defaults(), new Random(1)).decide(cands, H, HUNGER);
        assertEquals(List.of(ControllerType.OPERANT), consulted(decision));
        assertEquals(ControllerType.EPISODIC, decision.mostExpensiveAffordable());

        ArbitrationDecision single = new Arbiter(List.of(operant(decisive)), Params.defaults(), new Random(1))
                .decide(cands, H, HUNGER);
        assertEquals(ControllerType.OPERANT, single.mostExpensiveAffordable());
    }

    // ---- 9. Validation ---------------------------------------------------------------------

    @Test
    void decideRejectsEmptyAndNullCandidates() {
        Arbiter arbiter = new Arbiter(List.of(operant(TWO)), Params.defaults(), new Random(1));
        assertThrows(IllegalArgumentException.class, () -> arbiter.decide(List.of(), H, HUNGER));
        assertThrows(IllegalArgumentException.class, () -> arbiter.decide(null, H, HUNGER));
        assertThrows(IllegalArgumentException.class, () -> arbiter.decide(java.util.Arrays.asList((Action) null), H, HUNGER));
    }

    @Test
    void paramsOutsideTheirRangesAreRejected() {
        assertEquals(new Params(0.8, 0.03, 1.0), Params.defaults());
        assertThrows(IllegalArgumentException.class, () -> new Params(0.49, 0.03, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new Params(1.01, 0.03, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new Params(Double.NaN, 0.03, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new Params(0.8, -0.01, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new Params(0.8, 1.01, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new Params(0.8, 0.03, -1.0));
        assertThrows(IllegalArgumentException.class, () -> new Params(0.8, 0.03, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Params(0.8, 0.03, Double.POSITIVE_INFINITY));
    }

    @Test
    void anArbiterNeedsAtLeastOneController() {
        assertThrows(IllegalArgumentException.class, () -> new Arbiter(List.of(), Params.defaults(), new Random(1)));
        assertThrows(IllegalArgumentException.class, () -> new Arbiter(null, Params.defaults(), new Random(1)));
    }

    private static List<ControllerType> consulted(ArbitrationDecision decision) {
        return decision.consultations().stream().map(ArbitrationDecision.Consultation::controller).toList();
    }
}
