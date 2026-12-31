package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.PainSettings;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.testing.PainTestSettings;
import br.cefetmg.lsi.l2l.creature.testing.TestingHarness;
import br.cefetmg.lsi.l2l.stimuli.MechanicalStimulus;
import br.cefetmg.lsi.l2l.stimuli.NociceptiveStimulus;
import br.cefetmg.lsi.l2l.stimuli.TouchStimulus;
import br.cefetmg.lsi.l2l.world.PlantType;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Contact pain once for each touch (docs/plans/pain-recovery-on-the-clock.md, section 5b). Fake clock. */
public class MouthContactPainTest {

    private static final SequentialId CACTUS_A = new SequentialId(60L);
    private static final SequentialId CACTUS_B = new SequentialId(70L);

    private final AtomicLong clock = new AtomicLong();

    private TestingHarness harness(boolean oncePerTouch) {
        PainSettings pain = new PainSettings(false, PainSettings.DEFAULTS.recoveryRate(), oncePerTouch);
        return TestingHarness.builder().learningSettings(PainTestSettings.with(pain)).clock(clock::get).build();
    }

    private void contact(TestingHarness harness, SequentialId plant, long atMillis) {
        clock.set(TimeUnit.MILLISECONDS.toNanos(atMillis));
        harness.injectMechanical(new MechanicalStimulus(plant, plant.next(), PlantType.CACTUS));
    }

    private static int painEvents(TestingHarness harness) {
        return harness.homeostaticRecorder().ofType(NociceptiveStimulus.class).size();
    }

    @Test
    void byDefaultEveryContactGivesPain() {
        TestingHarness harness = harness(false);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_A, 33);
        contact(harness, CACTUS_A, 66);
        assertEquals(3, painEvents(harness));
    }

    @Test
    void oncePerTouchOnlyTheFirstContactOfATouchGivesPain() {
        TestingHarness harness = harness(true);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_A, 33);
        contact(harness, CACTUS_A, 66);
        assertEquals(1, painEvents(harness));
        assertEquals(0.3, harness.homeostaticRecorder().ofType(NociceptiveStimulus.class).get(0).painIntensity, 1e-12);
    }

    @Test
    void everyContactRefreshesTheTimeAlsoThoseWithoutPain() {
        TestingHarness harness = harness(true);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_A, 150);   // same touch, no pain, refreshes
        contact(harness, CACTUS_A, 300);   // 150 ms after the refresh, so still the same touch
        assertEquals(1, painEvents(harness));
    }

    @Test
    void aGapOfExactlyTheLimitIsTheSameTouchAndMoreIsANewOne() {
        TestingHarness harness = harness(true);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_A, 200);
        assertEquals(1, painEvents(harness));
        contact(harness, CACTUS_A, 401);
        assertEquals(2, painEvents(harness));
    }

    @Test
    void eachPlantHasItsOwnTouch() {
        TestingHarness harness = harness(true);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_B, 10);
        contact(harness, CACTUS_A, 20);
        contact(harness, CACTUS_B, 30);
        assertEquals(2, painEvents(harness));
    }

    @Test
    void perceptionDoesNotChange() {
        TestingHarness harness = harness(true);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_A, 33);
        assertEquals(2, harness.sensoryCortexRecorder().ofType(TouchStimulus.class).size());
    }

    @Test
    void oldEntriesAreRemoved() {
        TestingHarness harness = harness(true);
        Mouth mouth = (Mouth) harness.creature().component(Mouth.class);
        contact(harness, CACTUS_A, 0);
        contact(harness, CACTUS_B, 10);
        assertEquals(2, mouth.trackedPlants());
        contact(harness, CACTUS_B, 500);
        assertEquals(1, mouth.trackedPlants(), "the entry of A is older than the gap");
    }
}
