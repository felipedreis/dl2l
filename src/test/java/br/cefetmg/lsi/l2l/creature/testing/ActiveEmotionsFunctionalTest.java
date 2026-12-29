package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.stimuli.TediumStimulus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code simulation.activeEmotions} end to end through the in-process harness. Fixed seed, and fewer cycles than
 * {@link Constants#HOMEO_BATCH_SIZE}, so no wall-clock drive drift reaches the creature.
 */
class ActiveEmotionsFunctionalTest {

    private static final long SEED = 7L;
    private static final int CYCLES = 10;

    private static TestingHarness run(ActiveEmotions active) {
        TestingHarness harness = TestingHarness.builder().seed(SEED).activeEmotions(active).build();
        for (int i = 0; i < CYCLES; i++) harness.tick();
        return harness;
    }

    @Test
    void byDefaultTheTediumStimulusIsSent() {
        TestingHarness harness = run(ActiveEmotions.ALL);
        assertFalse(harness.homeostaticRecorder().ofType(TediumStimulus.class).isEmpty());
    }

    @Test
    void withTediumOffNoTediumStimulusIsSent() {
        TestingHarness harness = run(ActiveEmotions.of(List.of(Constants.HUNGER, Constants.SLEEP, Constants.PAIN)));
        assertFalse(harness.effectorCortexRecorder().messages().isEmpty(), "the creature still decides");
        assertTrue(harness.homeostaticRecorder().ofType(TediumStimulus.class).isEmpty());
        assertEquals(Constants.MIN_AROUSAL_LEVEL, harness.creature().emotions().getLevel(Constants.TEDIUM), 0.0);
    }
}
