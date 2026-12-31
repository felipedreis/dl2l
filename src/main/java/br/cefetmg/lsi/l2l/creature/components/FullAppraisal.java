package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Seeds;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.actionSelector.WorldModelFilter;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.components.appraisal.ActionSelection;
import br.cefetmg.lsi.l2l.creature.components.appraisal.ActionSelectionFactory;
import br.cefetmg.lsi.l2l.creature.components.appraisal.ApproachCommitment;
import br.cefetmg.lsi.l2l.creature.components.appraisal.ArbiterReport;
import br.cefetmg.lsi.l2l.creature.components.appraisal.ArbiterReporter;
import br.cefetmg.lsi.l2l.creature.components.appraisal.CandidateActions;
import br.cefetmg.lsi.l2l.creature.components.appraisal.CycleSelection;
import br.cefetmg.lsi.l2l.creature.components.appraisal.DecisionJournal;
import br.cefetmg.lsi.l2l.creature.components.appraisal.DriveFocus;
import br.cefetmg.lsi.l2l.creature.components.appraisal.FocusReading;
import br.cefetmg.lsi.l2l.creature.components.appraisal.InternalStateEncoder;
import br.cefetmg.lsi.l2l.creature.components.appraisal.MotorProgram;
import br.cefetmg.lsi.l2l.creature.components.appraisal.PlannerArm;
import br.cefetmg.lsi.l2l.creature.components.appraisal.SleepRegulator;
import br.cefetmg.lsi.l2l.creature.components.appraisal.TediumRegulation;
import br.cefetmg.lsi.l2l.creature.components.appraisal.TonicLevels;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.memory.ShortTermMemory;
import br.cefetmg.lsi.l2l.creature.ml.MLServiceExtension;
import br.cefetmg.lsi.l2l.creature.ml.ModelContract;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.creature.ml.SceneShadow;
import br.cefetmg.lsi.l2l.creature.ml.WorldModelEngine;
import br.cefetmg.lsi.l2l.creature.planner.ScenePlanner;
import br.cefetmg.lsi.l2l.stimuli.CorticalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EndocrineState;
import br.cefetmg.lsi.l2l.stimuli.NeuromodulatorState;
import br.cefetmg.lsi.l2l.stimuli.Stimulus;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The cognitive cycle: for each emotional stimulus it selects an action, lets the overrides replace it, and sends
 * the motor command to the effector cortex. This class keeps the order of the steps; each step's work is in a helper
 * of the {@code appraisal} package that this component owns and uses on its own thread only
 * (docs/plans/full-appraisal-refactor.md).
 *
 * <p>Created by felipe on 02/01/17.
 */
public class FullAppraisal extends CreatureComponent {

    private final LearningSettings learningSettings;
    private final MLServiceExtension.Impl mlExt;
    // Populated after preStart() creates the filter; shared with JepaExpectancyPredictor.
    private final AtomicReference<WorldModelFilter> wmFilterRef;
    private final long rootSeed;

    private ActiveEmotions activeEmotions = ActiveEmotions.ALL;
    private DisabledActions disabledActions = DisabledActions.NONE;
    private SceneModelExtension.Impl sceneExt;

    private MemorySystem memorySystem;
    private final TonicLevels tonics = new TonicLevels();
    private long cognitiveCycle = 0;

    // The helpers, all built in preStart().
    private DriveFocus driveFocus;
    private CandidateActions candidateActions;
    private ActionSelection actionSelection;
    private ApproachCommitment approachCommitment;
    private SleepRegulator sleep;
    private MotorProgram motorProgram;
    private TediumRegulation tedium;
    private ArbiterReporter arbiterReporter;
    private DecisionJournal journal;

    // Optional parts; each is null when its setting is off.
    private WorldModelEngine worldModelEngine;
    private InternalStateEncoder internalStateEncoder;
    /** Scene models in shadow mode (docs/plans/a6-scene-model-in-creature.md). */
    private SceneShadow sceneShadow;
    /** The scene-model planner (docs/plans/a6-planner-in-creature.md). */
    private PlannerArm planner;

    public FullAppraisal(SequentialId id, LearningSettings learningSettings, MLServiceExtension.Impl mlExt) {
        this(id, learningSettings, mlExt, null);
    }

    public FullAppraisal(SequentialId id, LearningSettings learningSettings, MLServiceExtension.Impl mlExt,
                         AtomicReference<WorldModelFilter> wmFilterRef) {
        this(id, learningSettings, mlExt, wmFilterRef, Seeds.fresh());
    }

    /** {@code rootSeed} is the run seed (SimulationSettingsExtension.seed()); see issue #95. */
    public FullAppraisal(SequentialId id, LearningSettings learningSettings, MLServiceExtension.Impl mlExt,
                         AtomicReference<WorldModelFilter> wmFilterRef, long rootSeed) {
        super(id);
        this.rootSeed = rootSeed;
        this.learningSettings = learningSettings;
        this.mlExt = mlExt;
        this.wmFilterRef = wmFilterRef;
    }

    /** The run's {@code simulation.activeEmotions}; all four unless the creature actor sets it. */
    public void setActiveEmotions(ActiveEmotions activeEmotions) {
        this.activeEmotions = activeEmotions;
    }

    /** The run's {@code simulation.disabledActions}; none unless the creature actor sets it. */
    public void setDisabledActions(DisabledActions disabledActions) {
        this.disabledActions = disabledActions;
    }

    /** The per-JVM scene models; needed only when shadow mode or the planner is on (set by the creature actor then). */
    public void setSceneModelExtension(SceneModelExtension.Impl ext) {
        this.sceneExt = ext;
    }

    @Override
    public void preStart() throws Exception {
        super.preStart();
        memorySystem = creature.memory();
        driveFocus = new DriveFocus(learningSettings);
        ModelContract contract = startWorldModel();
        sceneShadow = newSceneShadow();
        planner = newPlanner();
        actionSelection = new ActionSelectionFactory(learningSettings, creature, memorySystem, rootSeed, id.key, logger)
                .create(worldModelEngine, contract, wmFilterRef);
        candidateActions = new CandidateActions(disabledActions, learningSettings.isOrexinEnabled());
        approachCommitment = new ApproachCommitment(learningSettings.getApproachCommitment(),
                learningSettings.getApproachCommitmentMaxCycles(), random("commit"));
        sleep = new SleepRegulator(id, this::nextStimulusId, creature, row -> persist(row),
                learningSettings.isSleepHysteresisEnabled(), logger);
        motorProgram = new MotorProgram(id, this::nextStimulusId, creature, random("wander"));
        tedium = new TediumRegulation(id, this::nextStimulusId, creature, activeEmotions, learningSettings);
        arbiterReporter = new ArbiterReporter(actionSelection, memorySystem, driveFocus.isTracking());
        journal = new DecisionJournal(this, actionSelection, memorySystem, candidateActions, learningSettings,
                planner, sceneShadow, this::persist);
    }

    /**
     * Loads the contract and opens the engine, and returns the contract. Null when the world model is not wanted or,
     * as in TestingCreature, there is no ML service: the WORLD_MODEL filter is then silently left out.
     */
    private ModelContract startWorldModel() throws IOException {
        if (mlExt == null || !learningSettings.isFilterEnabled(ActionSelectionType.WORLD_MODEL)) {
            return null;
        }
        ModelContract contract = ModelContract.load(mlExt.modelDir());
        worldModelEngine = new WorldModelEngine(mlExt, id.key);
        internalStateEncoder = new InternalStateEncoder(contract, () -> creature.emotions(), tonics);
        return contract;
    }

    private SceneShadow newSceneShadow() {
        String shadowModels = learningSettings.getSceneShadowModels();
        if (shadowModels.isBlank()) return null;
        if (sceneExt == null) throw new IllegalStateException("sceneShadowModels is set but no SceneModelExtension was given");
        return new SceneShadow(sceneExt, id.key,
                Arrays.stream(shadowModels.split(",")).map(String::trim).filter(model -> !model.isEmpty()).toList());
    }

    private PlannerArm newPlanner() {
        if (learningSettings.getPlanner() == null) return null;
        if (sceneExt == null) throw new IllegalStateException("planner is set but no SceneModelExtension was given");
        ScenePlanner scenePlanner = new ScenePlanner(sceneExt, learningSettings.getPlanner(),
                Seeds.derive(rootSeed, "creature", id.key, "planner"), disabledActions);
        return new PlannerArm(scenePlanner, memorySystem);
    }

    /** One generator per random stream, each derived from the run seed and this creature's key (#95). */
    private Random random(String stream) {
        return new Random(Seeds.derive(rootSeed, "creature", id.key, stream));
    }

    @Override
    public void postStop() throws Exception {
        super.postStop();
        if (worldModelEngine != null) worldModelEngine.close();
        if (sceneShadow != null) sceneShadow.close();
        if (planner != null) planner.close();
    }

    @Override
    public void onReceive(Object message) {
        @SuppressWarnings("unchecked")
        List<Stimulus> stimuli = (List<Stimulus>) message;
        for (Stimulus stimulus : stimuli) {
            switch (stimulus) {
                case NeuromodulatorState state -> tonics.update(state);
                case EndocrineState state      -> tonics.update(state);
                case EmotionalStimulus emotion -> onEmotionalStimulus(emotion);
                default                        -> {}
            }
        }
    }

    /**
     * One cognitive cycle.
     *
     * <p>Ordering is intentional: selection must see the tonic levels updated earlier in the same batch; the
     * short-term memory and the tedium message see the action before the sleep gate; the gate enforces the minimum
     * sleep duration before the action can change; and the sleep state follows the <em>final</em> action.
     */
    private void onEmotionalStimulus(EmotionalStimulus emotional) {
        cognitiveCycle++;
        memorySystem.tickDecisionCycle();

        CycleSelection selection = select(emotional);
        Action action = override(selection, emotional);
        remember(action, emotional);
        tedium.onSelected(action.type);

        action = sleep.hold(action);
        ArbiterReport report = arbiterReporter.report(selection, action);
        sleep.observe(action, cognitiveCycle);
        CorticalStimulus cortical = motorProgram.command(action, emotional.behaviouralEfficiency);
        logger.fine(String.format("FullAppraisal[%s]: cortical angle=%.3f speed=%.3f",
                id, cortical.angle, cortical.speed));

        creature.effectorCortex().tell(cortical);
        journal.record(emotional, cortical, action, selection, report);
    }

    /** Conditions the learned filters on the current state, builds the candidate set and lets the selector pick. */
    private CycleSelection select(EmotionalStimulus emotional) {
        if (internalStateEncoder != null) {
            actionSelection.conditionWorldModel(internalStateEncoder);
        }
        if (learningSettings.isNeuromodulationEnabled()) {
            actionSelection.modulate(tonics);
        }
        List<Action> candidates = candidateActions.of(emotional.getPerceptions(), tonics.orexin());
        FocusReading focus = driveFocus.read(cognitiveCycle, emotional);
        return actionSelection.select(candidates, focus, emotional.behaviouralEfficiency);
    }

    /** The planner, then the approach commitment, may replace the selector's pick. */
    private Action override(CycleSelection selection, EmotionalStimulus emotional) {
        Action action = selection.chosen();
        if (planner != null) {
            action = planner.replace(action, emotional.getPerceptions(), selection.focus().levels(), selection.candidates());
        }
        return approachCommitment.apply(action, selection.candidates());
    }

    /**
     * Records the action and its perceptual context in short-term memory, the raw episodic buffer that feeds
     * consolidation during sleep.
     */
    private void remember(Action action, EmotionalStimulus emotional) {
        memorySystem.addShortTermMemory(new ShortTermMemory(
                action.type, action.perception.id, emotional.maxEmotion,
                action.perception, cognitiveCycle));

        logger.fine(String.format("FullAppraisal[%s]: selected=%s for=%s angle=%.3f dist=%.1f",
                id, action.type, action.perception.objectType,
                action.perception.angle, action.perception.distance));
    }
}
