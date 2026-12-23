package br.cefetmg.lsi.l2l.creature.planner;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.ml.PlannerModules;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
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
import java.util.function.Function;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Characterisation (golden-master) test of the scene planner with the one-slot-per-object models v5 and v6, in the style of
 * {@link ScenePlannerCharacterisationTest} (whose v3/v4 golden output is separate and unchanged): a fixed 30-cycle scenario whose candidate
 * lists carry the senses (objects seen and smelled, an object seen, smelled and touched, a touch-only object, the self entry, an empty
 * scene, changing drives, two overridden cycles, a held stretch) runs through {@code decide} with both models and two settings, and
 * what the planner returns must match {@code planner/scene_planner_objects_golden.txt}: the same decisions (rank, act, reason, plan
 * best), every number within the tolerance below.
 *
 * <p><b>The golden output is a regression guard recorded from this implementation (2026-12-17), not an independent reference</b>: it pins
 * the behaviour across refactors; its correctness rests on the parity tests (SceneShadowParityTest, SceneShadowObjectScenesTest) and the
 * encoding tests. Skipped on a platform other than the one that recorded it (the native libtorch differs). Regenerate (only when the
 * behaviour is meant to change) with {@code mvn test -Dtest=ScenePlannerObjectCharacterisationTest -Dplanner.golden.write=true}.
 *
 * <p>The planner runs v6 split (history encoded once per scene, ml/scene/export_planner.py), and the encoder then runs on a
 * different batch size from the rows', so the last float bits differ from the golden output (recorded unsplit, and left as it
 * was). The tolerance is {@value #TOLERANCE}, absolute for numbers up to 1 and relative above: the logged {@code ePlan} and
 * {@code eStill} are squared errors in units of the model's small one-step scales and reach tens. Measured: plan values differ by
 * at most 4.7e-7, the correlation by 3.6e-7, {@code ePlan} by 1.1e-5 on a value of 36; v5 not at all. A second test runs the same
 * scenario with the unsplit {@code scene_model.pt} beside the split one, with the same requirement.
 */
class ScenePlannerObjectCharacterisationTest {

    private static final String GOLDEN = "/planner/scene_planner_objects_golden.txt";
    private static final Path GOLDEN_SOURCE = Path.of("src/test/resources/planner/scene_planner_objects_golden.txt");
    private static final int CYCLES = 30;
    private static final long SEED = 7L;
    private static final double TOLERANCE = 1e-5;
    private static final Pattern NUMBER = Pattern.compile("-?\\d+\\.\\d{9}");
    /** From this cycle on the scene and the drives stay as they are. */
    private static final int HELD_FROM = 27;

    private static String platform() {
        return System.getProperty("os.name") + " " + System.getProperty("os.arch");
    }

    private static Perception entry(WorldObjectType type, long key, double distance, double angle, InteractionState sense) {
        return new Perception(type, new SequentialId(key), distance, angle, sense);
    }

    /** Five objects at a distance: some seen and smelled, some by one sense only. */
    private static List<Perception> farScene(double shrink) {
        return List.of(entry(FruitType.RED_APPLE, 1L, 80 * shrink, 0.3, InteractionState.SEEING),
                entry(FruitType.GREEN_APPLE, 2L, 40 * shrink, -0.5, InteractionState.SMELLING),
                entry(FruitType.RED_APPLE, 1L, 80 * shrink, 0.3, InteractionState.SMELLING),
                entry(FruitType.GRAY_APPLE, 3L, 120 * shrink, 1.0, InteractionState.SEEING),
                entry(PlantType.CACTUS, 4L, 60 * shrink, 2.0, InteractionState.SMELLING),
                entry(PlantType.CACTUS, 4L, 60 * shrink, 2.0, InteractionState.SEEING),
                entry(PlantType.ALOE, 5L, 100 * shrink, -1.2, InteractionState.SMELLING));
    }

    /** The red apple touched first, then seen and smelled in contact; the green apple seen; the creature itself. */
    private static List<Perception> contactScene(double shrink) {
        double near = FullAppraisal.contactDistance(FruitType.RED_APPLE) * 0.5;
        return List.of(entry(FruitType.RED_APPLE, 1L, 0.0, 0.0, InteractionState.TOUCHING),
                entry(FruitType.RED_APPLE, 1L, near, 0.1, InteractionState.SEEING),
                entry(FruitType.RED_APPLE, 1L, near, 0.1, InteractionState.SMELLING),
                entry(FruitType.GREEN_APPLE, 2L, 50 * shrink, -0.4, InteractionState.SEEING), self());
    }

    /** The green apple by touch only, the cactus smelled then seen, the aloe seen, the creature itself. */
    private static List<Perception> plantScene(double shrink) {
        return List.of(entry(FruitType.GREEN_APPLE, 2L, 0.0, 0.0, InteractionState.TOUCHING),
                entry(PlantType.CACTUS, 4L, 60 * shrink, 2.0, InteractionState.SMELLING),
                entry(PlantType.CACTUS, 4L, 60 * shrink, 2.0, InteractionState.SEEING),
                entry(PlantType.ALOE, 5L, 100 * shrink, -1.2, InteractionState.SEEING), self());
    }

    private static Perception self() {
        return new Perception(Self.get(), new SequentialId(100L), 0.0, 0.0);
    }

    private static List<Perception> sceneAt(int cycle) {
        double shrink = cycle >= HELD_FROM ? 1.0 : 1.0 - 0.02 * (cycle % 5);
        if (cycle <= 6 || (cycle >= 17 && cycle <= 22)) return farScene(shrink);
        if (cycle <= 10 || (cycle >= 23 && cycle <= 26)) return contactScene(shrink);
        if (cycle <= 14 || cycle >= 27) return plantScene(shrink);
        return cycle == 15 ? List.of(self()) : List.of();
    }

    private static double[] levelsAt(int cycle) {
        if (cycle > HELD_FROM) return levelsAt(HELD_FROM);
        return new double[]{0.5 + 0.15 * cycle, 0.3 + 0.1 * Math.sin(cycle), 0.1 * (cycle % 3), 0.2 + 0.05 * (cycle % 4)};
    }

    private static String number(double value) {
        return Double.isNaN(value) ? "NaN" : String.format(Locale.ROOT, "%.9f", value);
    }

    private static void run(SceneModelExtension.Impl extension, PlannerSettings settings, PlannerModules modules, StringBuilder out) {
        String label = String.format(Locale.ROOT, "%s depth %d beam %d discount %s correlation %s",
                settings.model(), settings.depth(), settings.beam(), settings.discount(), settings.correlation());
        try (ScenePlanner planner = new ScenePlanner(extension, settings, SEED, modules)) {
            for (int cycle = 1; cycle <= CYCLES; cycle++) {
                List<Perception> scene = sceneAt(cycle);
                double[] levels = levelsAt(cycle);
                List<Action> possible = new ArrayList<>();
                for (Perception perception : scene) possible.addAll(FullAppraisal.actionsForPerception(perception));
                PlannerDecision decision = planner.decide(cycle, scene, levels, possible);
                out.append(label).append(" | cycle ").append(cycle).append(" | ").append(describe(decision)).append('\n');
                boolean overridden = cycle == 9 || cycle == 20;   // a gate overrode the planner
                ActionType executed = decision == null || overridden ? ActionType.WANDER : decision.action();
                int targetRank = decision == null || overridden ? 0 : decision.rank();
                planner.record(cycle, executed, scene.isEmpty() ? null : scene.get(targetRank).id, levels);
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
        return withExtension(extension -> {
            StringBuilder out = new StringBuilder("# platform: ").append(platform()).append('\n');
            for (String model : List.of("v5", "v6")) runBothSettings(extension, model, extension.plannerModules(model), out);
            return out.toString();
        });
    }

    private static void runBothSettings(SceneModelExtension.Impl extension, String model, PlannerModules modules, StringBuilder out) {
        run(extension, new PlannerSettings(model, 10, 2, 0.95, 0.0), modules, out);
        run(extension, new PlannerSettings(model, 4, 1, 0.9, 0.5), modules, out);
    }

    private static <T> T withExtension(Function<SceneModelExtension.Impl, T> work) {
        ActorSystem system = ActorSystem.create("planner-objects-golden", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        try {
            return work.apply(SceneModelExtension.of(system));
        } finally {
            system.terminate();
        }
    }

    /** The two texts must be equal once every number is taken out, and the numbers, in order, within the tolerance. */
    private static void assertSameDecisions(String expected, String actual) {
        assertEquals(NUMBER.matcher(expected).replaceAll("#"), NUMBER.matcher(actual).replaceAll("#"), "decisions");
        List<Double> expectedNumbers = NUMBER.matcher(expected).results().map(found -> Double.parseDouble(found.group())).toList();
        List<Double> actualNumbers = NUMBER.matcher(actual).results().map(found -> Double.parseDouble(found.group())).toList();
        double largest = 0;
        double largestScaled = 0;
        for (int index = 0; index < expectedNumbers.size(); index++) {
            double difference = Math.abs(expectedNumbers.get(index) - actualNumbers.get(index));
            largest = Math.max(largest, difference);
            largestScaled = Math.max(largestScaled, difference / Math.max(1.0, Math.abs(expectedNumbers.get(index))));
        }
        System.out.printf("same decisions: %d numbers, largest difference %.2e, scaled %.2e%n", expectedNumbers.size(), largest, largestScaled);
        assertTrue(largestScaled <= TOLERANCE, "largest scaled difference " + largestScaled);
    }

    @Test
    void theSplitModelDecidesAsTheUnsplitOne() {
        withExtension(extension -> {
            StringBuilder unsplit = new StringBuilder();
            StringBuilder split = new StringBuilder();
            runBothSettings(extension, "v6", new PlannerModules(extension.model("v6"), null), unsplit);
            runBothSettings(extension, "v6", extension.plannerModules("v6"), split);
            assertSameDecisions(unsplit.toString(), split.toString());
            return null;
        });
    }

    @Test
    void thePlannerDecidesExactlyAsRecordedWithTheObjectSlotModels() throws IOException {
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
        assertSameDecisions(golden, scenario());
    }
}
