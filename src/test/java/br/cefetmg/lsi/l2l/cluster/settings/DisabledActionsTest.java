package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.creature.common.ActionType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DisabledActionsTest {

    @Test
    void nothingIsDisabledByDefault() {
        for (ActionType type : ActionType.values()) assertFalse(DisabledActions.NONE.contains(type));
    }

    @Test
    void namesAreReadInAnyCase() {
        assertTrue(DisabledActions.of(List.of("observe")).contains(ActionType.OBSERVE));
    }

    @Test
    void sleepWanderAndUnknownNamesAreRejected() {
        for (String name : List.of("sleep", "wander", "stare")) {
            assertThrows(IllegalArgumentException.class, () -> DisabledActions.of(List.of(name)), name);
        }
    }
}
