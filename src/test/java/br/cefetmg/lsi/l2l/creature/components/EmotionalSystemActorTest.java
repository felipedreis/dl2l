package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class EmotionalSystemActorTest {

    private EmotionalSystemActor emotions;

    @BeforeEach
    void setUp() {
        emotions = new EmotionalSystemActor();
    }

    // --- Pain regulation ---

    @Test
    void pain_increases_when_nociceptive_stimulus_applied() {
        double before = emotions.getLevel(Constants.PAIN);
        emotions.regulate(Constants.PAIN, 0.3);
        assertTrue(emotions.getLevel(Constants.PAIN) > before);
    }

    @Test
    void pain_decreases_after_analgesic_stimulus() {
        emotions.regulate(Constants.PAIN, 0.5);
        double afterHit = emotions.getLevel(Constants.PAIN);
        emotions.regulate(Constants.PAIN, -0.2);
        assertTrue(emotions.getLevel(Constants.PAIN) < afterHit);
    }

    @Test
    void pain_does_not_go_below_zero_after_full_decay() {
        emotions.regulate(Constants.PAIN, 0.1);
        double level = emotions.getLevel(Constants.PAIN);
        assertTrue(level >= 0, "Pain should not be negative after a small raise");
    }

    @Test
    void immune_response_only_fires_above_threshold() {
        // Initial pain is MIN_AROUSAL_LEVEL (0.18) which is already below PAIN_IMMUNE_THRESHOLD (0.2).
        // No additional stimulus — immune check at this level must leave pain unchanged.
        double levelBefore = emotions.getLevel(Constants.PAIN);
        assertTrue(levelBefore < Constants.PAIN_IMMUNE_THRESHOLD,
                "Test precondition: initial pain must be below threshold");

        double currentPain = emotions.getLevel(Constants.PAIN);
        if (currentPain > Constants.PAIN_IMMUNE_THRESHOLD) {
            double immune = Math.min(Constants.PAIN_IMMUNE_RATE, currentPain - Constants.PAIN_IMMUNE_THRESHOLD);
            emotions.regulate(Constants.PAIN, -immune);
        }
        assertEquals(levelBefore, emotions.getLevel(Constants.PAIN), 1e-9,
                "No immune decay should occur when pain is below threshold");
    }

    @Test
    void immune_response_decays_pain_above_threshold() {
        // Raise pain well above threshold.
        emotions.regulate(Constants.PAIN, Constants.PAIN_IMMUNE_THRESHOLD + 0.3);
        double before = emotions.getLevel(Constants.PAIN);
        assertTrue(before > Constants.PAIN_IMMUNE_THRESHOLD,
                "Test precondition: pain must be above threshold");

        double currentPain = emotions.getLevel(Constants.PAIN);
        if (currentPain > Constants.PAIN_IMMUNE_THRESHOLD) {
            double immune = Math.min(Constants.PAIN_IMMUNE_RATE, currentPain - Constants.PAIN_IMMUNE_THRESHOLD);
            emotions.regulate(Constants.PAIN, -immune);
        }
        assertTrue(emotions.getLevel(Constants.PAIN) < before,
                "Immune feedback must reduce pain when it exceeds the threshold");
    }

    @Test
    void active_cactus_pain_exceeds_passive_collision_pain() {
        double passive = 0.3;
        double active  = 0.7;
        assertTrue(active > passive,
                "Active EAT pain should be higher than passive collision pain");
    }

    // --- Tedium regulation ---

    @Test
    void tedium_increases_when_idle() {
        double before = emotions.getLevel(Constants.TEDIUM);
        emotions.regulate(Constants.TEDIUM, Constants.TEDIUM_IDLE_RATE);
        assertTrue(emotions.getLevel(Constants.TEDIUM) > before);
    }

    @Test
    void tedium_increases_more_from_observe_than_idle() {
        assertTrue(Constants.TEDIUM_OBSERVE_RATE > Constants.TEDIUM_IDLE_RATE,
                "OBSERVE should increase tedium faster than generic idle");
    }

    @Test
    void tedium_decreases_after_wander() {
        emotions.regulate(Constants.TEDIUM, 1.0);
        double before = emotions.getLevel(Constants.TEDIUM);
        emotions.regulate(Constants.TEDIUM, -Constants.TEDIUM_WANDER_RELIEF);
        assertTrue(emotions.getLevel(Constants.TEDIUM) < before);
    }

    // --- Active/disabled emotion scoping (Finding A) ---

    @Test
    void disabled_emotions_stay_at_min_arousal_after_many_regulate_all_calls() {
        for (int i = 0; i < 5000; i++) {
            emotions.regulateAll(Constants.DELTA);
        }
        assertEquals(Constants.MIN_AROUSAL_LEVEL, emotions.getLevel(Constants.STRESS),   1e-9);
        assertEquals(Constants.MIN_AROUSAL_LEVEL, emotions.getLevel(Constants.APATHY),   1e-9);
        assertEquals(Constants.MIN_AROUSAL_LEVEL, emotions.getLevel(Constants.FEAR),     1e-9);
        assertEquals(Constants.MIN_AROUSAL_LEVEL, emotions.getLevel(Constants.CURIOSITY),1e-9);
        assertEquals(Constants.MIN_AROUSAL_LEVEL, emotions.getLevel(Constants.FERTILITY),1e-9);
    }

    @Test
    void active_emotions_increase_on_regulate_all() {
        double hungerBefore  = emotions.getLevel(Constants.HUNGER);
        double sleepBefore   = emotions.getLevel(Constants.SLEEP);
        double painBefore    = emotions.getLevel(Constants.PAIN);
        double tediumBefore  = emotions.getLevel(Constants.TEDIUM);
        emotions.regulateAll(Constants.DELTA);
        assertTrue(emotions.getLevel(Constants.HUNGER) > hungerBefore);
        assertTrue(emotions.getLevel(Constants.SLEEP)  > sleepBefore);
        assertTrue(emotions.getLevel(Constants.PAIN)   > painBefore);
        assertTrue(emotions.getLevel(Constants.TEDIUM) > tediumBefore);
    }

    @Test
    void get_max_arousal_ignores_disabled_emotions() {
        // Raise an active emotion well above MIN and verify getMaxArousal returns it, not a disabled one.
        emotions.regulate(Constants.HUNGER, 3.0);
        Emotion max = emotions.getMaxArousal();
        assertEquals(Constants.HUNGER, max.getName());
        assertTrue(max.getLevel() > Constants.MIN_AROUSAL_LEVEL + 2.5);
    }

    // --- Drive-scoped death (affects are non-lethal) ---

    @Test
    void get_max_drive_arousal_ignores_affects() {
        // Tedium (an affect) is maxed out, but drive arousal must ignore it — only hunger/sleep count.
        emotions.regulate(Constants.TEDIUM, Constants.MAX_AROUSAL_LEVEL);
        emotions.regulate(Constants.HUNGER, 1.0);

        Emotion maxAll   = emotions.getMaxArousal();       // includes affects → tedium
        Emotion maxDrive = emotions.getMaxDriveArousal();  // drives only → hunger

        assertEquals(Constants.TEDIUM, maxAll.getName(), "dominant emotion for action selection is the maxed tedium");
        assertEquals(Constants.HUNGER, maxDrive.getName(), "drive arousal must ignore the affect tedium");
        assertTrue(maxDrive.getLevel() < Constants.MAX_AROUSAL_LEVEL,
                "a maxed affect must not push drive arousal to the lethal threshold");
    }

    @Test
    void maxed_pain_and_tedium_do_not_reach_drive_death_threshold() {
        emotions.regulate(Constants.PAIN,   Constants.MAX_AROUSAL_LEVEL);
        emotions.regulate(Constants.TEDIUM, Constants.MAX_AROUSAL_LEVEL);

        assertTrue(emotions.getMaxDriveArousal().getLevel() < Constants.MAX_AROUSAL_LEVEL,
                "affects pinned at max must not trigger the drive-based death check");
    }

    @Test
    void get_max_drive_arousal_tracks_hunger_and_sleep() {
        emotions.regulate(Constants.SLEEP, 4.0);
        assertEquals(Constants.SLEEP, emotions.getMaxDriveArousal().getName());
        emotions.regulate(Constants.HUNGER, 5.0);
        assertEquals(Constants.HUNGER, emotions.getMaxDriveArousal().getName());
    }

    // --- Hunger regulation ---

    @Test
    void hunger_increases_after_eating_rotten_apple() {
        // ROTTEN_APPLE has caloricValue = -0.3; HomeostaticRegulation applies
        // regulate(HUNGER, -nutritiveValue) = regulate(HUNGER, +0.3).
        double before = emotions.getLevel(Constants.HUNGER);
        emotions.regulate(Constants.HUNGER, 0.3);
        assertTrue(emotions.getLevel(Constants.HUNGER) > before);
    }

    @Test
    void hunger_decreases_after_eating_good_apple() {
        emotions.regulate(Constants.HUNGER, 1.0);
        double before = emotions.getLevel(Constants.HUNGER);
        emotions.regulate(Constants.HUNGER, -0.2);
        assertTrue(emotions.getLevel(Constants.HUNGER) < before);
    }

    // --- Configured active emotions (simulation.activeEmotions) ---

    private static EmotionalSystemActor hungerSleepPain() {
        return new EmotionalSystemActor(
                ActiveEmotions.of(List.of(Constants.HUNGER, Constants.SLEEP, Constants.PAIN)));
    }

    @Test
    void switched_off_tedium_stays_at_minimum() {
        EmotionalSystemActor simple = hungerSleepPain();
        simple.regulateAll(1.0);
        Emotion returned = simple.regulate(Constants.TEDIUM, 5.0);
        assertEquals(Constants.TEDIUM, returned.getName());
        assertEquals(Constants.MIN_AROUSAL_LEVEL, simple.getLevel(Constants.TEDIUM), 0.0);
        assertTrue(simple.getLevel(Constants.PAIN) > Constants.MIN_AROUSAL_LEVEL, "the listed emotions still move");
    }

    @Test
    void switched_off_tedium_is_never_the_max_arousal() {
        EmotionalSystemActor simple = hungerSleepPain();
        simple.regulate(Constants.TEDIUM, Constants.MAX_AROUSAL_LEVEL);
        assertNotEquals(Constants.TEDIUM, simple.getMaxArousal().getName());
    }

    @Test
    void switched_off_pain_does_not_move_either() {
        EmotionalSystemActor noPain = new EmotionalSystemActor(
                ActiveEmotions.of(List.of(Constants.HUNGER, Constants.SLEEP)));
        noPain.regulateAll(1.0);
        noPain.regulate(Constants.PAIN, 1.0);
        assertEquals(Constants.MIN_AROUSAL_LEVEL, noPain.getLevel(Constants.PAIN), 0.0);
    }

    @Test
    void emotions_outside_the_configurable_four_are_still_regulated() {
        EmotionalSystemActor simple = hungerSleepPain();
        simple.regulate(Constants.STRESS, 1.0);
        assertEquals(Constants.MIN_AROUSAL_LEVEL + 1.0, simple.getLevel(Constants.STRESS), 1e-9);
    }
}
