package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.stimuli.CorticalStimulus;
import br.cefetmg.lsi.l2l.stimuli.LuminousStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code simulation.disabledActions} end to end through the in-process harness, with fixed seeds. */
class DisabledActionsFunctionalTest {

    private static final long SEEDS = 40L;

    /** The first choice of a newborn that sees an apple, for each seed; later cycles are held by the sleep hysteresis. */
    private static List<ActionType> firstChoices(DisabledActions disabled) {
        List<ActionType> choices = new ArrayList<>();
        LongStream.rangeClosed(1, SEEDS).forEach(seed -> {
            TestingHarness harness = TestingHarness.builder().seed(seed).disabledActions(disabled)
                    .learningSettings(new LearningSettings(true, false, List.of(ActionSelectionType.RANDOM))).build();
            Point position = harness.creature().getPosition();
            SequentialId apple = new SequentialId(42L);
            harness.injectLuminous(new LuminousStimulus(apple, apple.next(), FruitType.RED_APPLE,
                    new Point(position.x + 100, position.y)));
            harness.tick();
            harness.effectorCortexRecorder().ofType(CorticalStimulus.class)
                    .forEach(stimulus -> choices.add(stimulus.action));
        });
        assertFalse(choices.isEmpty(), "the creatures still decide");
        return choices;
    }

    @Test
    void byDefaultTheCreatureCanObserve() {
        assertTrue(firstChoices(DisabledActions.NONE).contains(ActionType.OBSERVE));
    }

    @Test
    void aDisabledActionIsNeverChosen() {
        assertFalse(firstChoices(DisabledActions.of(List.of("observe"))).contains(ActionType.OBSERVE));
    }
}
