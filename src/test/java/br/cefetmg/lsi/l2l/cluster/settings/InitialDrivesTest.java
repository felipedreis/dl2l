package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.common.Constants;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InitialDrivesTest {

    private static InitialDrives parse(String block) {
        return InitialDrives.from(ConfigFactory.parseString(block));
    }

    @Test
    void nothingIsDrawnWhenNotConfigured() {
        assertTrue(InitialDrives.NONE.draw(1L).isEmpty());
        assertTrue(new Simulation(ConfigFactory.load("simulation")).getInitialDrives().draw(1L).isEmpty());
    }

    @Test
    void readsTheBlockOfTheSimulationConfig() {
        Simulation simulation = new Simulation(ConfigFactory.parseString("simulation.initialDrives.hunger { min = 3, max = 3 }")
                .withFallback(ConfigFactory.load("simulation")));
        assertEquals(Map.of(Constants.HUNGER, 3.0), simulation.getInitialDrives().draw(1L));
    }

    @Test
    void sameSeedSameLevelsInsideTheRanges() {
        InitialDrives drives = parse("hunger { min = 0.18, max = 6 }\n tedium { min = 2, max = 6.9 }");
        for (long seed = 0; seed < 200; seed++) {
            Map<String, Double> levels = drives.draw(seed);
            assertEquals(levels, drives.draw(seed));
            assertEquals(2, levels.size());
            assertTrue(levels.get(Constants.HUNGER) >= 0.18 && levels.get(Constants.HUNGER) <= 6);
            assertTrue(levels.get(Constants.TEDIUM) >= 2 && levels.get(Constants.TEDIUM) <= 6.9);
        }
    }

    @Test
    void theCollectionConfsLoad() {
        for (String density : new String[]{"dense", "mid", "sparse"}) {
            Simulation simulation = new Simulation(ConfigFactory.parseFile(new File("simulations/a6_collect3_" + density + ".conf")).resolve());
            assertEquals(4, simulation.getInitialDrives().draw(1L).size());
        }
    }

    @Test
    void rejectsUnknownDrivesAndBadRanges() {
        assertThrows(IllegalArgumentException.class, () -> parse("fear { min = 1, max = 2 }"));
        assertThrows(IllegalArgumentException.class, () -> parse("hunger { min = 0.1, max = 2 }"));
        assertThrows(IllegalArgumentException.class, () -> parse("hunger { min = 3, max = 2 }"));
        assertThrows(IllegalArgumentException.class, () -> parse("hunger { min = 1, max = 7 }"));
        assertThrows(IllegalArgumentException.class, () -> parse("tedium { min = 1, max = 7.1 }"));
        parse("tedium { min = 1, max = 7 }");   // not lethal: the maximum is allowed
    }
}
