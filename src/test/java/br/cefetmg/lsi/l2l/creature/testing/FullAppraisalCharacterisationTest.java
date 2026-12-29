package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.Emotion;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EndocrineState;
import br.cefetmg.lsi.l2l.stimuli.NeuromodulatorState;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Characterisation of {@link FullAppraisal}: scripted emotional, neuromodulator and endocrine messages go straight to the
 * component (not through {@code tick()}, whose metabolism depends on the wall clock), and the {@link CycleJournal} of
 * everything it sends and persists must be the one recorded before the refactor (docs/plans/full-appraisal-refactor.md).
 * The journals are written to {@code target/characterisation/} so a mismatch can be diffed.
 */
class FullAppraisalCharacterisationTest {

    private static final long SEED = 2029L;
    private static final double CONTACT = 12.0;

    /** What one scenario runs with. */
    private record Scenario(String name, LearningSettings settings, ActiveEmotions emotions, DisabledActions disabled, int cycles) {
    }

    private record Options(List<ActionSelectionType> filters, boolean neuromodulation, boolean tendency, boolean orexin,
                           boolean focal, boolean arbiter, boolean episodic, boolean fixedOrder, boolean hysteresis,
                           boolean transitionLog, double commitment, String shadow, PlannerSettings planner,
                           LearningSettings.ArbiterStopRule stopRule) {
    }

    private static Options chain(ActionSelectionType... filters) {
        return new Options(List.of(filters), false, false, false, false, false, false, false, true, false, 0.0, "", null,
                LearningSettings.ArbiterStopRule.TOP_TWO);
    }

    private static Options arbiter(boolean episodic, boolean fixedOrder, boolean hysteresis, double commitment,
                                   LearningSettings.ArbiterStopRule stopRule, String shadow, PlannerSettings planner) {
        return new Options(List.of(ActionSelectionType.TARGET_DISTANCE), false, true, false, true, true, episodic,
                fixedOrder, hysteresis, true, commitment, shadow, planner, stopRule);
    }

    private static LearningSettings settings(Options options) {
        return new LearningSettings(false, false, options.filters(), false, ExpectancyMode.DISCRETE,
                options.neuromodulation(), options.tendency(), options.orexin(), false, true, options.focal(), options.arbiter(),
                options.arbiter() ? LearningSettings.ActionSelectorMode.ARBITER : LearningSettings.ActionSelectorMode.FILTER_BASED,
                FocusTracker.Params.defaults().thetaOn(), FocusTracker.Params.defaults().thetaOff(), true, null,
                options.episodic(), options.fixedOrder(), EngramKeyEncoder.DEFAULT_LAMBDA, options.hysteresis(), null,
                options.stopRule(), true, LearningSettings.DEFAULT_ARBITER_THETA, options.transitionLog(),
                LearningSettings.DEFAULT_ARBITER_EPSILON, options.commitment(),
                LearningSettings.DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES, options.shadow(), options.planner());
    }

    private static Scenario scenario(String name, Options options) {
        return new Scenario(name, settings(options), ActiveEmotions.ALL, DisabledActions.NONE, 400);
    }

    private static Scenario modelScenario(String name, Options options, DisabledActions disabled) {
        return new Scenario(name, settings(options), ActiveEmotions.ALL, disabled, 90);
    }

    // ---- scenarios ------------------------------------------------------------------------------

    @Test
    void legacyChain() throws Exception {
        check(scenario("legacy", chain(ActionSelectionType.TARGET_DISTANCE, ActionSelectionType.AFFORDANCE,
                ActionSelectionType.RANDOM)));
    }

    @Test
    void fullChainWithNeuromodulationOrexinTransitionLogAndDisabledActions() throws Exception {
        Options options = new Options(List.of(ActionSelectionType.TARGET_DISTANCE, ActionSelectionType.MEMORY,
                ActionSelectionType.AFFORDANCE, ActionSelectionType.RANDOM), true, true, true, true, false, false, false,
                true, true, 0.3, "", null, LearningSettings.ArbiterStopRule.TOP_TWO);
        check(new Scenario("fullChain", settings(options), ActiveEmotions.of(List.of(Constants.HUNGER, Constants.SLEEP, Constants.PAIN)),
                DisabledActions.of(List.of("observe", "avoid")), 600));
    }

    @Test
    void arbiterWithSleepHysteresisAndApproachCommitment() throws Exception {
        check(scenario("arbiter", arbiter(false, false, true, 0.5, LearningSettings.ArbiterStopRule.TOP_TWO, "", null)));
    }

    @Test
    void episodicArbiter() throws Exception {
        check(scenario("episodic", arbiter(true, false, false, 0.0, LearningSettings.ArbiterStopRule.WHOLE_DRAW, "", null)));
        check(scenario("fixedOrder", arbiter(true, true, true, 0.0, LearningSettings.ArbiterStopRule.TOP_TWO, "", null)));
    }

    @Test
    void shadowModels() throws Exception {
        assumeRecordingPlatform();
        check(modelScenario("shadow", arbiter(false, false, true, 0.0, LearningSettings.ArbiterStopRule.TOP_TWO, "v3,v5", null),
                DisabledActions.of(List.of("avoid"))));
    }

    @Test
    void planner() throws Exception {
        assumeRecordingPlatform();
        for (String model : List.of("v3", "v6")) {
            check(modelScenario("planner-" + model, arbiter(false, false, true, 0.3, LearningSettings.ArbiterStopRule.TOP_TWO, "",
                    new PlannerSettings(model, 3, 2, 0.95)), DisabledActions.NONE));
        }
    }

    @Test
    void worldModelFilter() throws Exception {
        assumeRecordingPlatform();
        check(modelScenario("worldModel", chain(ActionSelectionType.TARGET_DISTANCE, ActionSelectionType.WORLD_MODEL,
                ActionSelectionType.RANDOM), DisabledActions.NONE));
    }

    /** Neural-model outputs are not bit-equal across CPUs, so those journals are compared only where they were recorded. */
    private static void assumeRecordingPlatform() {
        assumeTrue("aarch64".equals(System.getProperty("os.arch")) && System.getProperty("os.name").startsWith("Mac"),
                "model journals were recorded on macOS aarch64");
    }

    // ---- script ---------------------------------------------------------------------------------

    private static final WorldObjectType[] TYPES = {FruitType.RED_APPLE, FruitType.GREEN_APPLE, PlantType.CACTUS, PlantType.ALOE, null};

    private static void check(Scenario scenario) throws IOException, NoSuchAlgorithmException {
        CycleJournal journal = run(scenario);
        String text = String.join("\n", journal.lines()) + "\n";
        Path out = Path.of("target", "characterisation", scenario.name() + ".txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, text);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        System.out.println("CHARACTERISATION " + scenario.name() + " " + digest + " " + coverage(journal.lines()));
        assertEquals(GOLDEN.get(scenario.name()), digest, "journal of " + scenario.name() + " in " + out);
    }

    private static Map<String, Integer> coverage(List<String> lines) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> marks = new ArrayList<>(List.of("CholinergicStimulus{", "TediumStimulus{", "SleepStarted{", "SleepEpisodeState{",
                "ChosenActionState{", "ArbitrationDecisionState{", "DecisionStepState{", "PlannerValueState{", "ScenePredictionState{",
                "MemoryDecisionState{", "recordDecision", "recordFocusEvents"));
        for (ActionType type : ActionType.values()) marks.add("CorticalStimulus{action=" + type + ";");
        for (String mark : marks) {
            int count = 0;
            for (String line : lines) {
                for (int at = line.indexOf(mark); at >= 0; at = line.indexOf(mark, at + 1)) count++;
            }
            if (count > 0) counts.put(mark.replace("CorticalStimulus{action=", "act:").replaceAll("[{;]", ""), count);
        }
        return counts;
    }

    private static CycleJournal run(Scenario scenario) {
        CycleJournal journal = new CycleJournal();
        TestingHarness harness = TestingHarness.builder().learningSettings(scenario.settings()).seed(SEED)
                .activeEmotions(scenario.emotions()).disabledActions(scenario.disabled()).journal(journal).build();
        TestingCreature creature = harness.creature();
        Random script = new Random(SEED);
        train(creature);
        for (int cycle = 0; cycle < scenario.cycles(); cycle++) {
            // Blocks of 60 cycles; in the last 30 of each the creature is sleepy and alone, so sleep lasts long.
            boolean night = cycle % 60 >= 30;
            if (cycle % 15 == 0) setDrives(creature, script, night);
            creature.setVisionFieldPosition(script.nextDouble() * 2 * Math.PI);
            if (cycle % 7 == 0) injectTonics(harness, script, night);
            journal.note("cycle " + cycle);
            boolean oneObject = scenario.settings().isFilterEnabled(ActionSelectionType.AFFORDANCE);
            harness.inject(FullAppraisal.class, emotional(creature, script, night, oneObject));
            // A realised outcome for the act, so episodes close with returns and memory lays engrams.
            creature.memory().recordOutcome(new double[] {script.nextDouble() - 0.7, script.nextDouble() - 0.5,
                    script.nextDouble() - 0.5, script.nextDouble() - 0.5});
            if (cycle % 5 == 0) creature.memory().reinforceWarmTraces(script.nextDouble() - 0.6, creature.memory().currentDecisionCycle());
            harness.processUntilQuiescent();
        }
        return journal;
    }

    private static void injectTonics(TestingHarness harness, Random script, boolean night) {
        harness.inject(FullAppraisal.class, new NeuromodulatorState(new SequentialId(900L), new SequentialId(901L),
                script.nextDouble(), script.nextDouble(), script.nextDouble() * (night ? 4 : 7)));
        harness.inject(FullAppraisal.class, new EndocrineState(new SequentialId(902L), new SequentialId(903L),
                script.nextDouble(), script.nextDouble()));
    }

    private static EmotionalStimulus emotional(TestingCreature creature, Random script, boolean night, boolean oneObject) {
        List<Perception> scene = scene(creature, script, night, oneObject);
        Map<String, Emotion> drives = new LinkedHashMap<>();
        for (String drive : FocusTracker.DRIVES) {
            Emotion copy = new Emotion(drive);
            copy.setLevel(creature.emotions().getLevel(drive));
            drives.put(drive, copy);
        }
        return new EmotionalStimulus(new SequentialId(904L), new SequentialId(905L), scene, creature.emotions().getMaxArousal(),
                script.nextDouble(), drives);
    }

    /** A few learned preferences, so the learned selectors have something to act on and nights are spent asleep. */
    private static void train(TestingCreature creature) {
        for (int i = 0; i < 20; i++) {
            creature.operantConditioning().varyProbability(Self.get(), ActionType.SLEEP, 0.5, true);
            creature.operantConditioning().varyProbability(FruitType.RED_APPLE, ActionType.APPROACH, 0.2, true);
            creature.operantConditioning().varyProbability(FruitType.RED_APPLE, ActionType.EAT, 0.3, true);
            if (creature.operantStore() != null) {
                creature.operantStore().record(Self.get(), ActionType.SLEEP, 2.0 + 0.01 * i);
                creature.operantStore().record(FruitType.RED_APPLE, ActionType.APPROACH, 1.0 + 0.01 * i);
            }
        }
    }

    private static void setDrives(TestingCreature creature, Random script, boolean night) {
        for (String drive : FocusTracker.DRIVES) {
            double target = Constants.MIN_AROUSAL_LEVEL + script.nextDouble() * 4.5;
            if (night) target = drive.equals(Constants.SLEEP) ? 5.5 : Constants.MIN_AROUSAL_LEVEL;
            creature.emotions().regulate(drive, target - creature.emotions().getLevel(drive));
        }
    }

    /**
     * {@code oneObject}: at most one object in view. {@code ActionProbabilityFilter} walks a HashMap keyed by object type
     * enums, whose order differs between JVMs, so with two objects its random draws are not repeatable.
     */
    private static List<Perception> scene(TestingCreature creature, Random script, boolean night, boolean oneObject) {
        List<Perception> scene = new ArrayList<>();
        int only = oneObject ? script.nextInt(TYPES.length) : -1;
        for (int slot = 0; !night && slot < TYPES.length; slot++) {
            if (oneObject ? slot != only : script.nextDouble() >= 0.35) continue;
            SequentialId object = new SequentialId(100L + slot);
            double angle = script.nextDouble() * 2 * Math.PI - Math.PI;
            if (script.nextDouble() < 0.35) {
                double distance = script.nextDouble() * CONTACT;
                scene.add(new Perception(TYPES[slot], object, distance, angle, InteractionState.SEEING));
                if (script.nextBoolean()) scene.add(new Perception(TYPES[slot], object, 0, angle, InteractionState.TOUCHING));
            } else {
                scene.add(new Perception(TYPES[slot], object, 30 + script.nextDouble() * 220, angle, InteractionState.SEEING));
            }
        }
        if (scene.isEmpty()) {
            scene.add(new Perception(Self.get(), creature.id().father(), 0, creature.getVisionFieldPosition()));
        }
        return scene;
    }

    private static final Map<String, String> GOLDEN = Map.ofEntries(
            Map.entry("arbiter", "85dc54b36a64bb8a00a4de8744255e9afba06b3ef4896a737d6fdd205c9c7fb8"),
            Map.entry("episodic", "c08af22bbadf695985b12668a381ae01748828c802ea38068765ceb4d657c7fa"),
            Map.entry("fixedOrder", "fb6508bf1c928a5a1fe20f1eb8852bb60a515f6657bdcd7794bc017937451e3b"),
            Map.entry("fullChain", "0c46327e3959f51d9ebe92183d07e1508db91741ebcbda334eb83b5c86f113d8"),
            Map.entry("legacy", "a8ffce181e33d59317cb79a94810c4668db65d2aad933490eec5f09c16008d8c"),
            Map.entry("planner-v3", "5e6ff017aa998f269a5b5e78b0489dcc99fd7290bc2ee00dcb80c58b93153442"),
            Map.entry("planner-v6", "2a1b3fb8e805c131cc447ad246a5110f6c7b6f7468f8cb980acb6d0523a4dae5"),
            Map.entry("shadow", "9288a33132faf05c7cb681cc0e0205d64438c641d1a3344af16accd57478919f"),
            Map.entry("worldModel", "76bbf5447d0ae3cdbf363310db0796f8bf1cc7bdaa77b88e5296f0315d2423aa"));
}
