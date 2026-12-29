package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.common.Constants;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActiveEmotionsTest {

    private static Simulation simulation(Config override) {
        return new Simulation(override.withFallback(ConfigFactory.load("simulation")).resolve());
    }

    @Test
    void allFourAreActiveWhenNotConfigured() {
        ActiveEmotions active = simulation(ConfigFactory.empty()).getActiveEmotions();
        for (String name : List.of(Constants.HUNGER, Constants.SLEEP, Constants.PAIN, Constants.TEDIUM)) {
            assertTrue(active.contains(name), name);
        }
    }

    @Test
    void theHungerSleepPainConfLeavesOnlyTediumOut() {
        File conf = new File("simulations/affects_hunger_sleep_pain.conf");
        assertTrue(conf.isFile());
        ActiveEmotions active = simulation(ConfigFactory.parseFile(conf)).getActiveEmotions();
        for (String name : ActiveEmotions.CONFIGURABLE) {
            assertEquals(!name.equals(Constants.TEDIUM), active.contains(name), name);
        }
    }

    @Test
    void rejectsOtherNamesAndAMissingLethalDrive() {
        assertThrows(IllegalArgumentException.class, () -> ActiveEmotions.of(List.of("hunger", "sleep", "stress")));
        assertThrows(IllegalArgumentException.class, () -> ActiveEmotions.of(List.of("hunger", "sleep", "Pain")));
        assertThrows(IllegalArgumentException.class, () -> ActiveEmotions.of(List.of("hunger", "pain")));
        assertThrows(IllegalArgumentException.class, () -> ActiveEmotions.of(List.of("sleep", "tedium")));
        assertThrows(IllegalArgumentException.class, () -> ActiveEmotions.of(List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> simulation(ConfigFactory.parseString("simulation.activeEmotions = [hunger]")));
    }
}
