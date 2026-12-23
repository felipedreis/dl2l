package br.cefetmg.lsi.l2l.creature.arbiter;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.ClosedStep.CloseType;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests of {@link EpisodeBuffer} against the real implementation, with hand-computed expectations.
 *
 * <p>Most cases use {@code gamma = 0.5} and a value function with set point 0 and unit weights, so
 * {@code d(h) = ||max(0, h)||}. Hunger {@code h = (2, 0, 0, 0)} then has deficit 2, and an outcome
 * {@code K = (-1, 0, 0, 0)} lowers it to 1. Drive order is {@link FocusTracker#DRIVES}:
 * hunger, sleep, pain, tedium.
 */
class EpisodeBufferTest {

    private static final String HUNGER = "hunger";
    private static final String PAIN = "pain";
    private static final double GAMMA = 0.5;
    private static final double TOL = 1e-9;
    private static final double[] HUNGRY = {2, 0, 0, 0};
    private static final double[] PAINFUL = {0, 0, 3, 0};
    private static final double[] NO_K = {0, 0, 0, 0};
    private static final double[] RELIEF = {-1, 0, 0, 0};

    private static HomeostaticValue zeroSetPoint() {
        return new HomeostaticValue(new double[4], new double[] {1, 1, 1, 1});
    }

    private static Action act(ActionType type, int id) {
        return new Action(type, new Perception(null, new SequentialId(id), 10, 0));
    }

    private static void decide(EpisodeBuffer buffer, int cycle, ActionType type, double[] driveLevels, String focal, double chosenQ) {
        buffer.onDecision(cycle, act(type, cycle), driveLevels, focal, chosenQ);
    }

    /** A real {@link ReturnSink} that records what the buffer writes. */
    private static final class Collector implements ReturnSink {
        final List<List<ClosedStep>> calls = new ArrayList<>();

        @Override
        public void onClosed(List<ClosedStep> steps) {
            calls.add(steps);
        }

        List<ClosedStep> all() {
            List<ClosedStep> out = new ArrayList<>();
            calls.forEach(out::addAll);
            return out;
        }
    }

    private static ClosedStep at(List<ClosedStep> steps, int cycle) {
        return steps.stream().filter(step -> step.cycle() == cycle).findFirst()
                .orElseThrow(() -> new AssertionError("no step at cycle " + cycle + " in " + steps));
    }

    // 1. Regulated: Monte Carlo returns to the close cycle; value = V(G | H).
    @Test
    void regulatedEpisodeReturnsMonteCarloSumsToTheCloseCycle() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 5, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onOutcome(4, RELIEF);
        buffer.onFocus(new FocusEvent.Closed(6, HUNGER, FocusEvent.Outcome.REGULATED));

        decide(buffer, 6, null, NO_K, null, Double.NaN);
        assertEquals(0, collector.calls.size(), "a close is held until the next decision settles it");
        decide(buffer, 7, null, NO_K, null, Double.NaN);

        assertEquals(1, collector.calls.size());
        List<ClosedStep> steps = collector.calls.get(0);
        assertEquals(3, steps.size());
        // G_5 = 0; G_4 = -1; G_3 = 0.5 * -1 = -0.5. Values: d(2) - d(2 + G) = 2 - 2 - G_norm.
        ClosedStep s3 = at(steps, 3);
        ClosedStep s4 = at(steps, 4);
        ClosedStep s5 = at(steps, 5);
        assertArrayEquals(new double[] {-0.5, 0, 0, 0}, s3.driveReturns(), TOL);
        assertArrayEquals(new double[] {-1, 0, 0, 0}, s4.driveReturns(), TOL);
        assertArrayEquals(new double[] {0, 0, 0, 0}, s5.driveReturns(), TOL);
        assertEquals(2 - 1.5, s3.value(), TOL);
        assertEquals(2 - 1, s4.value(), TOL);
        assertEquals(0, s5.value(), TOL);
        assertTrue(s4.value() > s3.value(), "the eat step carries the largest credit");
        for (ClosedStep s : steps) {
            assertEquals(CloseType.REGULATED, s.closeType());
            assertEquals(6, s.closeCycle());
            assertEquals(0L, s.episodeId());
            assertEquals(HUNGER, s.drive());
            assertTrue(Double.isNaN(s.bootstrap()), "bootstrap is NaN unless pre-empted");
        }
    }

    // 2. Pre-empted: cut at the cut cycle; value adds gamma^(T-t) * B; the same drive resumes as a new segment.
    @Test
    void preemptedEpisodeIsCutAndAddsTheBootstrapOfTheDecisionAtTheCut() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        buffer.onOutcome(4, RELIEF);

        // Focus moves at cycle 5. Events come first, then the decision made under the new focus.
        buffer.onFocus(new FocusEvent.Suspended(5, HUNGER, PAIN));
        buffer.onFocus(new FocusEvent.Opened(5, PAIN));
        decide(buffer, 5, ActionType.AVOID, PAINFUL, PAIN, 0.8);
        assertEquals(0, collector.calls.size());
        decide(buffer, 6, ActionType.AVOID, PAINFUL, PAIN, Double.NaN);

        assertEquals(1, collector.calls.size());
        List<ClosedStep> steps = collector.calls.get(0);
        assertEquals(2, steps.size());
        // Cut at T = 5, B = Q of the decision at 5 = 0.8.
        // G_4 = -1 and G_3 = -0.5 (nothing after the cut). value = V + gamma^(T-t) * B.
        ClosedStep s3 = at(steps, 3);
        ClosedStep s4 = at(steps, 4);
        assertEquals((2 - 1.5) + 0.25 * 0.8, s3.value(), TOL);
        assertEquals((2 - 1) + 0.5 * 0.8, s4.value(), TOL);
        assertEquals(0.8, s3.bootstrap(), TOL);
        assertEquals(0.8, s4.bootstrap(), TOL);
        assertArrayEquals(new double[] {-0.5, 0, 0, 0}, s3.driveReturns(), TOL);
        for (ClosedStep s : steps) {
            assertEquals(CloseType.PREEMPTED, s.closeType());
            assertEquals(5, s.closeCycle());
            assertEquals(0L, s.episodeId());
        }
    }

    @Test
    void resumedEpisodeKeepsItsIdAndItsSegmentsAreNeverMixed() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Suspended(5, HUNGER, PAIN));
        buffer.onFocus(new FocusEvent.Opened(5, PAIN));
        decide(buffer, 5, ActionType.AVOID, PAINFUL, PAIN, Double.NaN);

        // Pain falls below threshold at 6 and hunger resumes in the same update.
        buffer.onFocus(new FocusEvent.Closed(6, PAIN, FocusEvent.Outcome.REGULATED));
        buffer.onFocus(new FocusEvent.Resumed(6, HUNGER));
        decide(buffer, 6, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        // Hunger's first segment (close at 5) is written at decision 6; pain's close at 6 at decision 7.
        assertEquals(1, collector.calls.size());
        decide(buffer, 7, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        assertEquals(2, collector.calls.size());
        buffer.onOutcome(8, RELIEF);
        buffer.onFocus(new FocusEvent.Closed(8, HUNGER, FocusEvent.Outcome.REGULATED));
        decide(buffer, 8, null, NO_K, null, Double.NaN);
        decide(buffer, 9, null, NO_K, null, Double.NaN);
        assertEquals(3, collector.calls.size());

        List<ClosedStep> firstHunger = collector.calls.get(0);
        List<ClosedStep> pain = collector.calls.get(1);
        List<ClosedStep> secondHunger = collector.calls.get(2);

        assertEquals(List.of(3, 4), firstHunger.stream().map(ClosedStep::cycle).toList());
        assertTrue(firstHunger.stream().allMatch(step -> step.closeType() == CloseType.PREEMPTED && step.episodeId() == 0));

        assertEquals(List.of(5), pain.stream().map(ClosedStep::cycle).toList());
        assertEquals(1L, pain.get(0).episodeId());
        assertEquals(CloseType.REGULATED, pain.get(0).closeType());

        // Second segment: steps 6 and 7, same episode id 0, closed by REGULATED at 8.
        // G_7 = 0.5 * -1 = -0.5; G_6 = 0.5 * -0.5 = -0.25. Steps 3 and 4 are not in it.
        assertEquals(List.of(6, 7), secondHunger.stream().map(ClosedStep::cycle).toList());
        assertTrue(secondHunger.stream().allMatch(step -> step.episodeId() == 0 && step.closeCycle() == 8));
        assertArrayEquals(new double[] {-0.25, 0, 0, 0}, at(secondHunger, 6).driveReturns(), TOL);
        assertArrayEquals(new double[] {-0.5, 0, 0, 0}, at(secondHunger, 7).driveReturns(), TOL);
        assertEquals(2 - 1.75, at(secondHunger, 6).value(), TOL);
    }

    @Test
    void suspendedEpisodeThatTimesOutWritesNothingAgain() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Suspended(4, HUNGER, PAIN));
        buffer.onFocus(new FocusEvent.Opened(4, PAIN));
        decide(buffer, 4, ActionType.AVOID, PAINFUL, PAIN, Double.NaN);
        decide(buffer, 5, ActionType.AVOID, PAINFUL, PAIN, Double.NaN);
        assertEquals(1, collector.calls.size(), "the suspended hunger segment is written at its cut");

        // The suspension expires as TIMED_OUT, and pain closes at 6.
        buffer.onFocus(new FocusEvent.Closed(6, HUNGER, FocusEvent.Outcome.TIMED_OUT));
        buffer.onFocus(new FocusEvent.Closed(6, PAIN, FocusEvent.Outcome.REGULATED));
        decide(buffer, 6, null, NO_K, null, Double.NaN);
        decide(buffer, 7, null, NO_K, null, Double.NaN);

        long hungerSteps = collector.all().stream().filter(step -> step.drive().equals(HUNGER)).count();
        assertEquals(1L, hungerSteps, "the hunger step is written exactly once");
        assertEquals(2, collector.calls.size(), "one call for the cut hunger segment, one for pain");
    }

    // 3. Timed out: APPROACH steps are zeroed; a consummatory step keeps its Monte Carlo return.
    @Test
    void timedOutEpisodeZeroesOnlyApproachSteps() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 5, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onOutcome(4, RELIEF);
        buffer.onFocus(new FocusEvent.Closed(6, HUNGER, FocusEvent.Outcome.TIMED_OUT));
        decide(buffer, 6, null, NO_K, null, Double.NaN);
        decide(buffer, 7, null, NO_K, null, Double.NaN);

        assertEquals(1, collector.calls.size());
        List<ClosedStep> steps = collector.calls.get(0);
        ClosedStep approach = at(steps, 3);
        ClosedStep eat = at(steps, 4);
        ClosedStep lateApproach = at(steps, 5);
        // Without zeroing, the approach at 3 would be worth 0.5 (G_3 = -0.5).
        assertArrayEquals(new double[4], approach.driveReturns(), TOL);
        assertEquals(0, approach.value(), TOL);
        assertArrayEquals(new double[] {-1, 0, 0, 0}, eat.driveReturns(), TOL);
        assertEquals(2 - 1, eat.value(), TOL);
        assertEquals(0, lateApproach.value(), TOL);
        for (ClosedStep s : steps) {
            assertEquals(CloseType.TIMED_OUT, s.closeType());
            assertTrue(Double.isNaN(s.bootstrap()));
        }
    }

    // 3b. With the zeroing switched off (docs/plans/operant-kalman-and-stop-rule.md, section 3) every step keeps its Monte Carlo return.
    @Test
    void timedOutEpisodeKeepsEveryReturnWhenZeroingIsOff() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1, false);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 5, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onOutcome(4, RELIEF);
        buffer.onFocus(new FocusEvent.Closed(6, HUNGER, FocusEvent.Outcome.TIMED_OUT));
        decide(buffer, 6, null, NO_K, null, Double.NaN);
        decide(buffer, 7, null, NO_K, null, Double.NaN);

        List<ClosedStep> steps = collector.calls.get(0);
        ClosedStep approach = at(steps, 3);
        ClosedStep eat = at(steps, 4);
        ClosedStep lateApproach = at(steps, 5);
        // The approach at 3 precedes the relief at 4 by one cycle: G_3 = gamma * G_4 = gamma * (-1, 0, 0, 0). The one at 5 follows it: 0.
        assertArrayEquals(new double[] {-GAMMA, 0, 0, 0}, approach.driveReturns(), TOL);
        assertEquals(GAMMA, approach.value(), TOL);
        assertArrayEquals(new double[] {-1, 0, 0, 0}, eat.driveReturns(), TOL);
        assertEquals(0, lateApproach.value(), TOL);
    }

    // 4. Death: the lethal deviation is the last outcome; open and held segments are written at once.
    @Test
    void deathWritesTheOpenSegmentWithTheLethalDeviationAsItsLastOutcome() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.AVOID, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.AVOID, HUNGRY, HUNGER, Double.NaN);
        double[] lethal = {0, 0, 10, 0};
        buffer.onDeath(5, lethal);

        assertEquals(1, collector.calls.size(), "death writes without waiting for a settle decision");
        List<ClosedStep> steps = collector.calls.get(0);
        // G_5 = lethal; G_4 = 0.5 * lethal = (0,0,5,0); G_3 = 0.5 * (0,0,5,0) = (0,0,2.5,0).
        ClosedStep s4 = at(steps, 4);
        ClosedStep s3 = at(steps, 3);
        assertArrayEquals(new double[] {0, 0, 5, 0}, s4.driveReturns(), TOL);
        assertArrayEquals(new double[] {0, 0, 2.5, 0}, s3.driveReturns(), TOL);
        assertEquals(2 - Math.sqrt(29), s4.value(), TOL);
        assertEquals(2 - Math.sqrt(10.25), s3.value(), TOL);
        assertTrue(s4.value() < 0 && s3.value() < 0, "every buffered step is strongly negative");
        for (ClosedStep s : steps) {
            assertEquals(CloseType.DEATH, s.closeType());
            assertEquals(5, s.closeCycle());
        }
    }

    @Test
    void deathLeavesAlreadyWrittenSuspendedEpisodeAlone() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.AVOID, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Suspended(4, HUNGER, PAIN));
        buffer.onFocus(new FocusEvent.Opened(4, PAIN));
        decide(buffer, 4, ActionType.AVOID, PAINFUL, PAIN, Double.NaN);
        buffer.onDeath(5, new double[] {0, 0, 10, 0});

        assertEquals(2, collector.calls.size());
        // The held hunger cut at 4 is written at its own cycle, without the death outcome.
        ClosedStep hunger = collector.calls.get(0).get(0);
        assertEquals(CloseType.PREEMPTED, hunger.closeType());
        assertEquals(4, hunger.closeCycle());
        assertArrayEquals(new double[4], hunger.driveReturns(), TOL);
        // The open pain segment carries the lethal outcome: G_4 = 0.5 * (0,0,10,0) = (0,0,5,0).
        ClosedStep pain = collector.calls.get(1).get(0);
        assertEquals(CloseType.DEATH, pain.closeType());
        assertEquals(1L, pain.episodeId());
        assertArrayEquals(new double[] {0, 0, 5, 0}, pain.driveReturns(), TOL);
        assertEquals(3 - 8, pain.value(), TOL);
    }

    // 5. Not queried while open: nothing is written while an episode is open.
    @Test
    void openEpisodeWritesNothingUntilItCloses() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 5, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        assertTrue(collector.calls.isEmpty());
    }

    // 6. Settle rule: an outcome stamped up to the close cycle counts; one stamped later does not.
    @Test
    void lateOutcomeStampedAtTheCloseCycleCountsAndLaterOneDoesNot() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 5, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Closed(6, HUNGER, FocusEvent.Outcome.REGULATED));
        // Arrives after the close event, stamped with the close cycle: counted.
        buffer.onOutcome(6, RELIEF);
        // Stamped after the close cycle: not counted, even though it arrives before the settle decision.
        buffer.onOutcome(7, new double[] {-10, 0, 0, 0});
        decide(buffer, 6, null, NO_K, null, Double.NaN);
        decide(buffer, 7, null, NO_K, null, Double.NaN);

        assertEquals(1, collector.calls.size());
        // G_6 = -1 (not a step); G_5 = -0.5; G_4 = -0.25; G_3 = -0.125. The -10 at cycle 7 is absent.
        ClosedStep s5 = at(collector.calls.get(0), 5);
        ClosedStep s3 = at(collector.calls.get(0), 3);
        assertArrayEquals(new double[] {-0.5, 0, 0, 0}, s5.driveReturns(), TOL);
        assertArrayEquals(new double[] {-0.125, 0, 0, 0}, s3.driveReturns(), TOL);
        assertEquals(2 - 1.5, s5.value(), TOL);
        assertEquals(2 - 1.875, s3.value(), TOL);
    }

    // 7. No-focus decisions are not buffered.
    @Test
    void decisionsWithoutFocusAreNotBuffered() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        decide(buffer, 3, ActionType.APPROACH, HUNGRY, null, Double.NaN);
        buffer.onFocus(new FocusEvent.Opened(4, HUNGER));
        decide(buffer, 4, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Closed(5, HUNGER, FocusEvent.Outcome.REGULATED));
        decide(buffer, 5, null, NO_K, null, Double.NaN);
        decide(buffer, 6, null, NO_K, null, Double.NaN);

        assertEquals(1, collector.calls.size());
        assertEquals(List.of(4), collector.calls.get(0).stream().map(ClosedStep::cycle).toList());
    }

    @Test
    void defaultGammaIsTheTraceHalfLifeAndTheDefaultSettleIsOneCycle() {
        assertEquals(Math.pow(2, -0.2), EpisodeBuffer.DEFAULT_GAMMA, 1e-15);
        assertEquals(1, EpisodeBuffer.DEFAULT_SETTLE_CYCLES);

        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint());
        Collector collector = new Collector();
        buffer.addSink(collector);
        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.APPROACH, HUNGRY, HUNGER, Double.NaN);
        buffer.onOutcome(4, RELIEF);
        buffer.onFocus(new FocusEvent.Closed(4, HUNGER, FocusEvent.Outcome.REGULATED));
        decide(buffer, 4, null, NO_K, null, Double.NaN);
        assertTrue(collector.calls.isEmpty());
        decide(buffer, 5, null, NO_K, null, Double.NaN);

        // G_3 = gamma * -1 with the default gamma; value = 2 - (2 - gamma) = gamma.
        assertEquals(1, collector.calls.size());
        assertEquals(Math.pow(2, -0.2), collector.calls.get(0).get(0).value(), TOL);
    }

    // 8. Constructor and input validation.
    @Test
    void constructorAndInputsAreValidated() {
        HomeostaticValue valueFunction = zeroSetPoint();
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(null));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, -0.1, 1));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, 1.5, 1));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, Double.NaN, 1));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, GAMMA, 0));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, GAMMA, -1));
        assertThrows(IllegalArgumentException.class, () -> new EpisodeBuffer(valueFunction, 1, 1).addSink(null));
        // gamma = 1 (no discount) and any settle >= 1 are accepted.
        new EpisodeBuffer(valueFunction, 1, 1);
        new EpisodeBuffer(valueFunction, GAMMA, 3);

        EpisodeBuffer buffer = new EpisodeBuffer(valueFunction, GAMMA, 1);
        assertThrows(IllegalArgumentException.class, () -> buffer.onOutcome(3, new double[] {1, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> buffer.onOutcome(3, new double[] {Double.NaN, 0, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> buffer.onDeath(3, new double[] {0, Double.POSITIVE_INFINITY, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> decide2(buffer, null));
        assertThrows(IllegalArgumentException.class,
                () -> buffer.onDecision(3, act(ActionType.EAT, 1), HUNGRY, null, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> buffer.onDecision(3, act(ActionType.EAT, 1), new double[] {1, 2}, null, Double.NaN));
    }

    private static void decide2(EpisodeBuffer buffer, Action action) {
        buffer.onDecision(3, action, HUNGRY, null, Double.NaN);
    }

    @Test
    void stateMachineInvariantViolationsAreReported() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        assertThrows(IllegalStateException.class, () -> buffer.onFocus(new FocusEvent.Opened(4, PAIN)));
        assertThrows(IllegalStateException.class, () -> buffer.onFocus(new FocusEvent.Suspended(4, PAIN, HUNGER)));
        assertThrows(IllegalStateException.class, () -> buffer.onFocus(new FocusEvent.Resumed(4, PAIN)));
    }

    // Review follow-up: the K of an episode's first act can arrive before the Opened event is processed.
    @Test
    void outcomeArrivingBeforeOpenedStillCountsForTheFirstStep() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onOutcome(3, RELIEF);
        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Closed(4, HUNGER, FocusEvent.Outcome.REGULATED));
        decide(buffer, 5, ActionType.WANDER, NO_K, null, Double.NaN);

        assertEquals(1.0, at(collector.all(), 3).value(), TOL);
    }

    @Test
    void oldOutcomesWithNoLiveSegmentAreEventuallyDropped() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onOutcome(1, RELIEF);
        decide(buffer, 10, ActionType.WANDER, NO_K, null, Double.NaN);
        buffer.onFocus(new FocusEvent.Opened(10, HUNGER));
        decide(buffer, 10, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Closed(11, HUNGER, FocusEvent.Outcome.REGULATED));
        decide(buffer, 12, ActionType.WANDER, NO_K, null, Double.NaN);

        assertEquals(0.0, at(collector.all(), 10).value(), TOL);
    }

    // Review follow-up: a sink that throws must not starve the sinks after it.
    @Test
    void failingSinkDoesNotStopTheNextSink() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(steps -> { throw new IllegalStateException("boom"); });
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.EAT, HUNGRY, HUNGER, Double.NaN);
        buffer.onFocus(new FocusEvent.Closed(4, HUNGER, FocusEvent.Outcome.REGULATED));
        decide(buffer, 5, ActionType.WANDER, NO_K, null, Double.NaN);

        assertEquals(1, collector.all().size());
    }

    // Found by the p105 check run (finite_food, creature 343): kill() reads the death cycle from the memory system, and
    // FullAppraisal can record one more decision before it is stopped, so the last step can be later than the death
    // cycle. The open episode must still be written, not lost.
    @Test
    void deathAtAnEarlierCycleThanTheLastStepStillWritesTheOpenEpisode() {
        EpisodeBuffer buffer = new EpisodeBuffer(zeroSetPoint(), GAMMA, 1);
        Collector collector = new Collector();
        buffer.addSink(collector);

        buffer.onFocus(new FocusEvent.Opened(3, HUNGER));
        decide(buffer, 3, ActionType.WANDER, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 4, ActionType.WANDER, HUNGRY, HUNGER, Double.NaN);
        decide(buffer, 5, ActionType.WANDER, HUNGRY, HUNGER, Double.NaN);
        buffer.onDeath(4, new double[] {7, 0, 0, 0});

        assertEquals(3, collector.all().size());
        collector.all().forEach(step -> assertEquals(CloseType.DEATH, step.closeType()));
    }
}
