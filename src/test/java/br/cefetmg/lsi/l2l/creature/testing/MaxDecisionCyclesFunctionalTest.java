package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.common.Point;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The cycle cap ends a creature's life after exactly that many cognitive cycles, and is off by default. */
class MaxDecisionCyclesFunctionalTest {

    private static TestingHarness harness(int maxDecisionCycles) {
        return TestingHarness.builder().position(new Point(100, 100)).worldBoundaries(new Point(1000, 1000))
                .seed(7L).maxDecisionCycles(maxDecisionCycles).build();
    }

    @Test
    void theCreatureLivesUntilTheCapAndThenDies() {
        TestingHarness harness = harness(5);
        for (int cycle = 1; cycle <= 4; cycle++) {
            harness.tick();
            assertTrue(harness.creature().isAlive(), "alive after cycle " + cycle);
        }
        harness.tick();
        assertFalse(harness.creature().isAlive(), "dead at the fifth cycle");
    }

    @Test
    void withoutACapTheCreatureKeepsLiving() {
        TestingHarness harness = harness(0);
        for (int cycle = 1; cycle <= 30; cycle++) {
            harness.tick();
        }
        assertTrue(harness.creature().isAlive());
    }
}
