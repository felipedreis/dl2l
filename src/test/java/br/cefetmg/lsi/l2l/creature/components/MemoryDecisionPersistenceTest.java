package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.bd.ChosenActionState;
import br.cefetmg.lsi.l2l.creature.bd.MemoryDecisionState;
import br.cefetmg.lsi.l2l.creature.testing.TestingHarness;
import br.cefetmg.lsi.l2l.stimuli.LuminousStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that FullAppraisal logs what the episodic-memory filter had to go on (issue #84).
 *
 * <p>{@code chosen_action_state.actionselectiontype = MEMORY} already says memory won a decision;
 * these rows say how much evidence it had, which is what distinguishes a working mechanism from a
 * merely wired-up one. The two behaviours worth pinning down are that a row appears only when the
 * filter is actually in the chain, and that a cycle which never reaches the filter logs nothing
 * rather than re-logging the previous cycle's decision.
 */
public class MemoryDecisionPersistenceTest {

    private static LearningSettings withMemory() {
        return new LearningSettings(true, false,
                List.of(ActionSelectionType.TARGET_DISTANCE,
                        ActionSelectionType.AFFORDANCE,
                        ActionSelectionType.MEMORY,
                        ActionSelectionType.RANDOM));
    }

    private static LearningSettings withoutMemory() {
        return new LearningSettings(true, false,
                List.of(ActionSelectionType.TARGET_DISTANCE,
                        ActionSelectionType.AFFORDANCE,
                        ActionSelectionType.RANDOM));
    }

    /** Puts two visible apples in front of the creature so a decision has something to choose between. */
    private static void showTwoApples(TestingHarness harness) {
        Point position = harness.creature().getPosition();
        SequentialId red = new SequentialId(84_001L);
        SequentialId green = new SequentialId(84_002L);
        harness.injectLuminous(
                new LuminousStimulus(red, red.next(), FruitType.RED_APPLE,
                        new Point(position.x + 40, position.y)),
                new LuminousStimulus(green, green.next(), FruitType.GREEN_APPLE,
                        new Point(position.x + 60, position.y)));
    }

    @Test
    void a_consultation_is_logged_when_the_memory_filter_is_in_the_chain() {
        TestingHarness harness = TestingHarness.builder().learningSettings(withMemory()).build();

        showTwoApples(harness);
        harness.tick();

        List<ChosenActionState> chosen = harness.bdSink().ofType(ChosenActionState.class);
        assertFalse(chosen.isEmpty(), "the cycle must have reached a decision for this test to mean anything");

        List<MemoryDecisionState> decisions = harness.bdSink().ofType(MemoryDecisionState.class);
        assertFalse(decisions.isEmpty(),
                "MemoryFilter was in the chain, so at least one consultation should have been logged");
        assertTrue(decisions.stream().allMatch(decision -> decision.getCandidates() >= 0));
    }

    @Test
    void nothing_is_logged_when_the_memory_filter_is_disabled() {
        TestingHarness harness = TestingHarness.builder().learningSettings(withoutMemory()).build();

        showTwoApples(harness);
        harness.tick();

        assertFalse(harness.bdSink().ofType(ChosenActionState.class).isEmpty(),
                "the cycle must have reached a decision for this test to mean anything");
        assertTrue(harness.bdSink().ofType(MemoryDecisionState.class).isEmpty(),
                "no MEMORY filter in the chain means no consultations to log");
    }

    @Test
    void consultations_are_never_logged_more_often_than_decisions() {
        TestingHarness harness = TestingHarness.builder().learningSettings(withMemory()).build();

        showTwoApples(harness);
        for (int i = 0; i < 5; i++) {
            harness.tick();
        }

        int decisions = harness.bdSink().ofType(ChosenActionState.class).size();
        int consultations = harness.bdSink().ofType(MemoryDecisionState.class).size();

        assertTrue(consultations <= decisions,
                "takeLastDecision() clears the record, so a cycle that never reached the filter "
                        + "must not re-log a stale one (got " + consultations + " consultations "
                        + "for " + decisions + " decisions)");
    }

    @Test
    void decided_rows_are_exactly_the_ones_that_narrowed_the_candidates() {
        // This is the invariant analyses rely on to measure memory's influence. It cannot be read
        // off chosen_action_state any more: memory now hands the surviving actions to the operant
        // table instead of returning one, so AFFORDANCE usually takes the selection credit.
        TestingHarness harness = TestingHarness.builder().learningSettings(withMemory()).build();

        showTwoApples(harness);
        for (int i = 0; i < 5; i++) {
            harness.tick();
        }

        List<MemoryDecisionState> decisions = harness.bdSink().ofType(MemoryDecisionState.class);
        assertFalse(decisions.isEmpty(), "the filter must have been consulted for this to mean anything");
        for (MemoryDecisionState d : decisions) {
            assertTrue(d.getReturned() <= d.getCandidates(),
                    "a filter cannot return more actions than it was given");
            assertEquals(d.getReturned() < d.getCandidates(), d.isDecided(),
                    "decided must mean, and only mean, that memory narrowed the candidate set");
            assertEquals(d.isDecided(), d.getObjectType() != null,
                    "a decision names the object it chose; a pass-through names nothing");
            assertTrue(d.getScored() <= d.getObjects(),
                    "only candidate objects can be scored, so `objects` is `scored`'s denominator");
        }
    }

    @Test
    void logged_consultations_carry_distinct_sequence_numbers() {
        TestingHarness harness = TestingHarness.builder().learningSettings(withMemory()).build();

        showTwoApples(harness);
        for (int i = 0; i < 5; i++) {
            harness.tick();
        }

        List<Long> seqs = harness.bdSink().ofType(MemoryDecisionState.class).stream()
                .map(MemoryDecisionState::getSeq).toList();
        assertEquals(seqs.size(), seqs.stream().distinct().count(),
                "each logged consultation needs its own seq to be orderable within a cycle");
    }
}
