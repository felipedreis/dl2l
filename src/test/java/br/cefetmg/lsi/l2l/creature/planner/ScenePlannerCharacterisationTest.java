package br.cefetmg.lsi.l2l.creature.planner;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Characterisation (golden-master) test of the scene planner: a fixed 30-cycle scenario (scenes with a duplicated object, the
 * self entry, an empty scene, changing drive levels, two overridden cycles, and a held stretch where nothing changes) runs through {@code decide} with both models and two
 * settings, and everything the planner returns must equal the recorded output in {@code planner/scene_planner_golden.txt}.
 * It pins the planner's behaviour across refactors. The golden output depends on the native libtorch build, so the test is skipped
 * on a platform other than the one that recorded it. Regenerate (only when the behaviour is meant to change) with
 * {@code mvn test -Dtest=ScenePlannerCharacterisationTest -Dplanner.golden.write=true}.
 */
class ScenePlannerCharacterisationTest {

    private static final String GOLDEN = "/planner/scene_planner_golden.txt";
    private static final Path GOLDEN_SOURCE = Path.of("src/test/resources/planner/scene_planner_golden.txt");
    private static final int CYCLES = 30;
    private static final long SEED = 7L;

    private static String platform() {
        return System.getProperty("os.name") + " " + System.getProperty("os.arch");
    }

    private static Perception self() {
        return new Perception(Self.get(), new SequentialId(100L), 0.0, 0.0);
    }

    /** The scene of a cycle: the schedule repeats scenes for a few cycles so that kept plans can run, and distances shrink a little each cycle. */
    private static List<Perception> sceneAt(int cycle) {
        double shrink = cycle >= HELD_FROM ? 1.0 : 1.0 - 0.02 * (cycle % 5);
        double near = FullAppraisal.contactDistance(FruitType.RED_APPLE) * 0.5;
        List<Perception> scene = new ArrayList<>();
        if (cycle <= 6 || (cycle >= 17 && cycle <= 22)) {
            scene.add(new Perception(FruitType.RED_APPLE, new SequentialId(1L), 80 * shrink, 0.3));
            scene.add(new Perception(FruitType.GREEN_APPLE, new SequentialId(2L), 40 * shrink, -0.5));
            scene.add(new Perception(FruitType.GRAY_APPLE, new SequentialId(3L), 120 * shrink, 1.0));
            scene.add(new Perception(PlantType.CACTUS, new SequentialId(4L), 60 * shrink, 2.0));
            scene.add(new Perception(PlantType.ALOE, new SequentialId(5L), 100 * shrink, -1.2));
        } else if (cycle <= 10 || (cycle >= 23 && cycle <= 26)) {
            scene.add(new Perception(FruitType.RED_APPLE, new SequentialId(1L), near, 0.1));
            scene.add(new Perception(FruitType.RED_APPLE, new SequentialId(1L), near + 1.0, 0.1)); // the same object by touch and by sight
            scene.add(new Perception(FruitType.GREEN_APPLE, new SequentialId(2L), 50 * shrink, -0.4));
            scene.add(self());
        } else if (cycle <= 14 || cycle >= 27) {
            scene.add(new Perception(FruitType.GREEN_APPLE, new SequentialId(2L), 45 * shrink, -0.4));
            scene.add(new Perception(PlantType.CACTUS, new SequentialId(4L), 60 * shrink, 2.0));
            scene.add(new Perception(PlantType.ALOE, new SequentialId(5L), 100 * shrink, -1.2));
            scene.add(self());
        } else if (cycle == 15) {
            scene.add(self());
        }
        return scene; // cycle 16: empty
    }

    /** From this cycle on the scene and the drives stay as they are, so the observed change is zero and the correlation undefined. */
    private static final int HELD_FROM = 27;

    private static double[] levelsAt(int cycle) {
        if (cycle > HELD_FROM) return levelsAt(HELD_FROM);
        return new double[]{0.5 + 0.15 * cycle, 0.3 + 0.1 * Math.sin(cycle), 0.1 * (cycle % 3), 0.2 + 0.05 * (cycle % 4)};
    }

    private static String number(double value) {
        return Double.isNaN(value) ? "NaN" : String.format(Locale.ROOT, "%.9f", value);
    }

    private static void run(SceneModelExtension.Impl extension, PlannerSettings settings, StringBuilder out) {
        String label = String.format(Locale.ROOT, "%s depth %d beam %d discount %s correlation %s",
                settings.model(), settings.depth(), settings.beam(), settings.discount(), settings.correlation());
        try (ScenePlanner planner = new ScenePlanner(extension, settings, SEED)) {
            for (int cycle = 1; cycle <= CYCLES; cycle++) {
                List<Perception> scene = sceneAt(cycle);
                double[] levels = levelsAt(cycle);
                List<Action> possible = new ArrayList<>();
                for (Perception perception : scene) possible.addAll(FullAppraisal.actionsForPerception(perception));
                PlannerDecision decision = planner.decide(cycle, scene, levels, possible);
                out.append(label).append(" | cycle ").append(cycle).append(" | ").append(describe(decision)).append('\n');
                ActionType executed = decision == null ? ActionType.WANDER : decision.action();
                SequentialId target = decision == null || scene.isEmpty() ? null : scene.get(decision.rank()).id;
                if (cycle == 9 || cycle == 20) {
                    executed = ActionType.WANDER; // a gate overrode the planner
                    target = scene.isEmpty() ? null : scene.get(0).id;
                }
                planner.record(cycle, executed, target, levels);
            }
        }
    }

    private static String describe(PlannerDecision decision) {
        if (decision == null) return "no decision";
        StringBuilder text = new StringBuilder();
        text.append("rank ").append(decision.rank()).append(' ').append(decision.action()).append(' ').append(decision.reason().code())
                .append(" | corr ").append(number(decision.correlation())).append(" ePlan ").append(number(decision.planError()))
                .append(" eStill ").append(number(decision.stillError()));
        ScenePlan plan = decision.plan();
        if (plan != null) {
            text.append(" | best ").append(plan.best().rank()).append(' ').append(plan.best().action()).append(' ')
                    .append(number(plan.best().value())).append(" | values");
            for (CandidateValue value : plan.values()) {
                text.append(' ').append(value.rank()).append(':').append(value.action()).append('=').append(number(value.value()));
            }
        }
        return text.toString();
    }

    private static String scenario() {
        ActorSystem system = ActorSystem.create("planner-golden", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        try {
            SceneModelExtension.Impl extension = SceneModelExtension.of(system);
            StringBuilder out = new StringBuilder("# platform: ").append(platform()).append('\n');
            for (String model : List.of("v3", "v4")) {
                run(extension, new PlannerSettings(model, 10, 2, 0.95, 0.0), out);
                run(extension, new PlannerSettings(model, 4, 1, 0.9, 0.5), out);
            }
            return out.toString();
        } finally {
            system.terminate();
        }
    }

    @Test
    void thePlannerDecidesExactlyAsRecorded() throws IOException {
        if (Boolean.getBoolean("planner.golden.write")) {
            Files.createDirectories(GOLDEN_SOURCE.getParent());
            Files.writeString(GOLDEN_SOURCE, scenario(), StandardCharsets.UTF_8);
            return;
        }
        String golden;
        try (InputStream goldenStream = getClass().getResourceAsStream(GOLDEN)) {
            Assumptions.assumeTrue(goldenStream != null, "no golden output recorded");
            golden = new String(goldenStream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String recordedOn = golden.lines().findFirst().orElse("");
        Assumptions.assumeTrue(recordedOn.equals("# platform: " + platform()),
                "golden output recorded on another platform (native libtorch differs): " + recordedOn);
        assertEquals(golden, scenario());
    }
}
