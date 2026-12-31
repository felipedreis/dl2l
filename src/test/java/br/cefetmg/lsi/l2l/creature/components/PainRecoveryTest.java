package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.PainSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.DriveOutcomeState;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.testing.PainTestSettings;
import br.cefetmg.lsi.l2l.creature.testing.TestingHarness;
import br.cefetmg.lsi.l2l.stimuli.AnalgesicStimulus;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;
import br.cefetmg.lsi.l2l.stimuli.NociceptiveStimulus;
import br.cefetmg.lsi.l2l.world.PlantType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pain recovery on the cognitive clock (docs/plans/pain-recovery-on-the-clock.md). Time is a fake clock, so nothing
 * here depends on the speed of the computer.
 */
public class PainRecoveryTest {

    private static final double RATE = 0.05;
    private static final long CYCLE_NANOS = 100_000_000L;      // any fixed step: the amount is rate * dt * 30
    private static final double CYCLES_PER_STEP = CYCLE_NANOS / 1e9 * Constants.TARGET_CYCLE_HZ;
    private static final PainSettings CLOCK = new PainSettings(true, RATE, false);

    private static TestingHarness harness(PainSettings pain, AtomicLong clock) {
        return TestingHarness.builder().learningSettings(PainTestSettings.with(pain)).clock(clock::get).build();
    }

    private static TestingHarness harness(PainSettings pain) {
        return harness(pain, new AtomicLong());
    }

    private static void setPain(TestingHarness harness, double level) {
        harness.creature().emotions().regulate(Constants.PAIN, level - pain(harness));
    }

    private static double pain(TestingHarness harness) {
        return harness.creature().emotions().getLevel(Constants.PAIN);
    }

    private static void inject(TestingHarness harness, AnalgesicStimulus stimulus) {
        harness.inject(HomeostaticRegulation.class, stimulus);
    }

    private static AnalgesicStimulus passive(double delta) {
        SequentialId sid = new SequentialId(777L);
        return new AnalgesicStimulus(sid, sid.next(), delta, null, null);
    }

    // ---- the owner clamp ----

    @Test
    void passiveRecoveryRemovesItsAmount() {
        TestingHarness harness = harness(CLOCK);
        setPain(harness, 0.90);
        inject(harness, passive(0.05));
        assertEquals(0.85, pain(harness), 1e-9);
    }

    @Test
    void passiveRecoveryStopsAtTheThreshold() {
        TestingHarness harness = harness(CLOCK);
        setPain(harness, 0.22);
        inject(harness, passive(0.05));
        assertEquals(Constants.PAIN_IMMUNE_THRESHOLD, pain(harness), 1e-9);
    }

    @Test
    void passiveRecoveryDoesNothingAtOrBelowTheThreshold() {
        TestingHarness harness = harness(CLOCK);
        setPain(harness, Constants.PAIN_IMMUNE_THRESHOLD);
        inject(harness, passive(0.05));
        assertEquals(Constants.PAIN_IMMUNE_THRESHOLD, pain(harness), 1e-9);
        setPain(harness, Constants.MIN_AROUSAL_LEVEL);
        inject(harness, passive(0.05));
        assertEquals(Constants.MIN_AROUSAL_LEVEL, pain(harness), 1e-9);
        assertTrue(harness.bdSink().ofType(DriveOutcomeState.class).stream().allMatch(row -> row.getDPain() == 0.0),
                "a recovery that changes nothing writes no pain row");
    }

    @Test
    void aloeIsNotClampedAtTheThreshold() {
        TestingHarness harness = harness(CLOCK);
        SequentialId sid = new SequentialId(777L);
        setPain(harness, 0.90);
        inject(harness, new AnalgesicStimulus(sid, sid.next(), 0.5, ActionType.EAT, PlantType.ALOE));
        assertEquals(0.40, pain(harness), 1e-9);
        setPain(harness, 0.19);
        inject(harness, new AnalgesicStimulus(sid, sid.next(), 0.5, ActionType.EAT, PlantType.ALOE));
        assertEquals(Constants.MIN_AROUSAL_LEVEL, pain(harness), 1e-9);
    }

    // ---- no loop ----

    private static void bite(TestingHarness harness) {
        SequentialId sid = new SequentialId(777L);
        harness.inject(HomeostaticRegulation.class,
                new NociceptiveStimulus(sid, sid.next(), 0.7, ActionType.EAT, PlantType.CACTUS));
    }

    @Test
    void onTheClockNothingRecoversWithoutATick() {
        TestingHarness harness = harness(CLOCK);
        setPain(harness, Constants.PAIN_IMMUNE_THRESHOLD);
        bite(harness);
        assertEquals(0.90, pain(harness), 1e-9);
        assertTrue(harness.homeostaticRecorder().ofType(AnalgesicStimulus.class).isEmpty(), "no self-message");
    }

    @Test
    void theOldLoopStillRecoversAtOnceByDefault() {
        TestingHarness harness = harness(PainSettings.DEFAULTS);
        setPain(harness, Constants.PAIN_IMMUNE_THRESHOLD);
        bite(harness);
        assertTrue(pain(harness) <= Constants.PAIN_IMMUNE_THRESHOLD + Constants.PAIN_IMMUNE_RATE + 1e-9);
    }

    // ---- the tick sends the recovery ----

    private static void tickAfter(TestingHarness harness, AtomicLong clock, long nanos) {
        clock.addAndGet(nanos);
        harness.tick();
    }

    private static List<AnalgesicStimulus> recoveries(TestingHarness harness) {
        return harness.homeostaticRecorder().ofType(AnalgesicStimulus.class);
    }

    @Test
    void aTickSendsRateTimesElapsedCycles() {
        AtomicLong clock = new AtomicLong();
        TestingHarness harness = harness(CLOCK, clock);
        setPain(harness, 0.90);
        tickAfter(harness, clock, CYCLE_NANOS);
        tickAfter(harness, clock, 2 * CYCLE_NANOS);
        List<AnalgesicStimulus> sent = recoveries(harness);
        assertEquals(2, sent.size());
        assertEquals(RATE * CYCLES_PER_STEP, sent.get(0).delta, 1e-12);
        assertEquals(RATE * 2 * CYCLES_PER_STEP, sent.get(1).delta, 1e-12);
        assertNull(sent.get(0).action);
        assertNull(sent.get(0).objectType);
    }

    @Test
    void nothingIsSentWhenPainIsAtTheThreshold() {
        AtomicLong clock = new AtomicLong();
        TestingHarness harness = harness(CLOCK, clock);
        setPain(harness, Constants.PAIN_IMMUNE_THRESHOLD);
        tickAfter(harness, clock, CYCLE_NANOS);
        assertTrue(recoveries(harness).isEmpty());
    }

    @Test
    void theDecisionSeesThePainBeforeThisTicksRecovery() {
        AtomicLong clock = new AtomicLong();
        TestingHarness harness = harness(CLOCK, clock);
        setPain(harness, 0.90);
        tickAfter(harness, clock, CYCLE_NANOS);
        tickAfter(harness, clock, CYCLE_NANOS);
        List<EmotionalStimulus> decisions = harness.fullRecorder().ofType(EmotionalStimulus.class);
        double first = decisions.get(0).drives.get(Constants.PAIN).getLevel();
        double second = decisions.get(1).drives.get(Constants.PAIN).getLevel();
        assertEquals(0.90, first, 1e-9);
        assertEquals(0.90 - RATE * CYCLES_PER_STEP, second, 1e-9);
    }

    @Test
    void ticksBringAPainOfOneBiteBackToTheThresholdAndStopThere() {
        AtomicLong clock = new AtomicLong();
        TestingHarness harness = harness(CLOCK, clock);
        setPain(harness, Constants.PAIN_IMMUNE_THRESHOLD);
        bite(harness);
        long cycle = 1_000_000_000L / Constants.TARGET_CYCLE_HZ;
        for (int i = 0; i < 13; i++) tickAfter(harness, clock, cycle);
        assertTrue(pain(harness) > Constants.PAIN_IMMUNE_THRESHOLD, "0.7 at 0.05 per cycle needs 14 cycles");
        for (int i = 0; i < 3; i++) tickAfter(harness, clock, cycle);
        assertEquals(Constants.PAIN_IMMUNE_THRESHOLD, pain(harness), 1e-9);
    }

    private static double totalSent(long[] gaps) {
        AtomicLong clock = new AtomicLong();
        TestingHarness harness = harness(CLOCK, clock);
        setPain(harness, Constants.MAX_AROUSAL_LEVEL);
        for (long gap : gaps) tickAfter(harness, clock, gap);
        return recoveries(harness).stream().mapToDouble(sent -> sent.delta).sum();
    }

    @Test
    void theSumDependsOnElapsedTimeNotOnTheNumberOfTicks() {
        double oneTick = totalSent(new long[] {300_000_000L});
        double threeTicks = totalSent(new long[] {100_000_000L, 100_000_000L, 100_000_000L});
        assertEquals(oneTick, threeTicks, 1e-9);
    }

    @Test
    void withPainSwitchedOffNothingIsSentAndTheLevelStays() {
        AtomicLong clock = new AtomicLong();
        TestingHarness harness = TestingHarness.builder().learningSettings(PainTestSettings.with(CLOCK)).clock(clock::get)
                .activeEmotions(ActiveEmotions.of(List.of(Constants.HUNGER, Constants.SLEEP, Constants.TEDIUM))).build();
        bite(harness);
        tickAfter(harness, clock, CYCLE_NANOS);
        tickAfter(harness, clock, CYCLE_NANOS);
        assertTrue(recoveries(harness).isEmpty());
        assertEquals(Constants.MIN_AROUSAL_LEVEL, pain(harness), 0.0);
    }

    // ---- rows ----

    @Test
    void eachRecoveryWritesOneBaselineRowAndTheRowsSumToTheChange() {
        TestingHarness harness = harness(CLOCK);
        setPain(harness, 0.90);
        for (int i = 0; i < 4; i++) inject(harness, passive(0.05));
        List<DriveOutcomeState> rows = harness.bdSink().ofType(DriveOutcomeState.class);
        assertEquals(4, rows.size());
        for (DriveOutcomeState row : rows) {
            assertEquals(DriveOutcomeState.BASELINE, row.getAction());
            assertNull(row.getObjectType());
            assertEquals(-0.05, row.getDPain(), 1e-9);
        }
        assertEquals(pain(harness) - 0.90, rows.stream().mapToDouble(DriveOutcomeState::getDPain).sum(), 1e-9);
    }

    @Test
    void settingsRejectABadRate() {
        for (double bad : new double[] {0.0, -0.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new PainSettings(true, bad, false), "rate " + bad);
        }
    }
}
