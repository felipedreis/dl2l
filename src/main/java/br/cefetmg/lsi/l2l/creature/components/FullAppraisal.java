package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.creature.arbiter.Arbiter;
import br.cefetmg.lsi.l2l.creature.arbiter.ArbitrationDecision;
import br.cefetmg.lsi.l2l.creature.arbiter.DecisionRecord;
import br.cefetmg.lsi.l2l.creature.arbiter.ExecutedEstimate;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusEvent;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Seeds;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.ArbiterActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionProbabilityFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.FilterBasedActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.SelectionContext;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionTendencyFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.MemoryFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.RandomFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.TargetDistanceFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.WorldModelFilter;
import br.cefetmg.lsi.l2l.creature.ml.MLServiceExtension;
import br.cefetmg.lsi.l2l.creature.ml.ModelContract;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.creature.ml.SceneShadow;
import br.cefetmg.lsi.l2l.creature.ml.WorldModelEngine;
import br.cefetmg.lsi.l2l.creature.planner.CandidateValue;
import br.cefetmg.lsi.l2l.creature.planner.PlannerDecision;
import br.cefetmg.lsi.l2l.creature.planner.ScenePlan;
import br.cefetmg.lsi.l2l.creature.planner.ScenePlanner;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.bd.ArbitrationDecisionState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusStateBuilder;
import br.cefetmg.lsi.l2l.creature.bd.ChosenActionState;
import br.cefetmg.lsi.l2l.creature.bd.DecisionPerceptState;
import br.cefetmg.lsi.l2l.creature.bd.PlannerValueState;
import br.cefetmg.lsi.l2l.creature.bd.DecisionStepState;
import br.cefetmg.lsi.l2l.creature.bd.MemoryDecisionState;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.ComponentRef;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.memory.ShortTermMemory;
import br.cefetmg.lsi.l2l.creature.bd.SleepEpisodeState;
import br.cefetmg.lsi.l2l.creature.ml.SleepStarted;
import br.cefetmg.lsi.l2l.stimuli.CholinergicStimulus;
import br.cefetmg.lsi.l2l.stimuli.CorticalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EndocrineState;
import br.cefetmg.lsi.l2l.stimuli.NeuromodulatorState;
import br.cefetmg.lsi.l2l.stimuli.Stimulus;
import br.cefetmg.lsi.l2l.stimuli.TediumStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Created by felipe on 02/01/17.
 */
public class FullAppraisal extends CreatureComponent {

    private final LearningSettings learningSettings;
    private final MLServiceExtension.Impl mlExt;
    // Populated after preStart() creates the filter; shared with JepaExpectancyPredictor.
    private final AtomicReference<WorldModelFilter> wmFilterRef;

    private ActionSelector actionSelection;
    /** Issue #104: the arbiter selector when {@code actionSelector = ARBITER}, else null (the same object as actionSelection). */
    private ArbiterActionSelector arbiterSelection;
    /** Issue #104: this cycle's selection inputs, kept for the chosenQ lookup after the hysteresis gate. */
    private SelectionContext cycleContext;
    /** Issue #104: this cycle's arbiter decision; null unless {@code actionSelector = ARBITER}. */
    private ArbitrationDecision cycleDecision;
    /** Issue #105: the executed action's estimates this cycle, after the gate; null outside the arbiter mode. */
    private ExecutedEstimate cycleExecuted;
    /** Issue #105: the decision cycle of this cycle's row (equals {@code DecisionRecord.cycle}, the join key). */
    private long cycleDecisionCycle;
    /** Issue #105: orders {@link ArbitrationDecisionState} rows within a creature. */
    private long arbitrationDecisionSeq = 0;
    private MemorySystem memorySystem;
    private WorldModelEngine worldModelEngine;
    /** Scene models in shadow mode (docs/plans/a6-scene-model-in-creature.md); null when sceneShadowModels is empty. */
    private SceneShadow sceneShadow;
    private SceneModelExtension.Impl sceneExt;
    /** The scene-model planner (docs/plans/a6-planner-in-creature.md); null when the arbiter chooses. */
    private ScenePlanner planner;
    private PlannerDecision lastDecision;
    private WorldModelFilter worldModelFilter;
    private MemoryFilter memoryFilter;
    private ModelContract contract;

    /** Orders {@link MemoryDecisionState} rows within a creature. */
    private long memoryDecisionSeq = 0;

    // Neuromodulation: eventually-consistent tonic snapshots broadcast by NeuromodulatorSystem.
    private ActionProbabilityFilter affordanceFilter;
    private double daTonic = 0.0;
    private double serotoninTonic = 0.0;
    private double orexinTonic = 0.0;
    // Endocrine: cortisol tonic level from HPA axis, cached for encodeInternalState().
    private double cortisolTonic = 0.0;

    private final long rootSeed;
    private Random wanderRandom;
    // Approach commitment (docs/experiments/a6_approach_recipe.md): a data-generating device, off unless configured.
    private Random commitRandom;
    private SequentialId committedTarget;
    private int commitCyclesLeft;
    private List<Action> cycleCandidates = List.of();

    private long cognitiveCycle = 0;
    private final SleepEpisode sleepEpisode = new SleepEpisode();

    /** Issue #99: null unless {@code focalDriveEnabled}; then the source of the emotion filters see. */
    private FocusTracker focusTracker;
    /** Focal drive of the decision being made; null when the flag is off or no episode is open. */
    private String focalDrive;
    /** Issue #110: the tracker's events of the current cycle, sent with the decision; empty when none. */
    private List<FocusEvent> cycleFocusEvents = List.of();
    /** Issue #110: drive levels of the current cycle in {@link FocusTracker#DRIVES} order. */
    private double[] cycleLevels;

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

    private ActiveEmotions activeEmotions = ActiveEmotions.ALL;

    /** The run's {@code simulation.activeEmotions}; all four unless the creature actor sets it. */
    public void setActiveEmotions(ActiveEmotions activeEmotions) {
        this.activeEmotions = activeEmotions;
    }

    private DisabledActions disabledActions = DisabledActions.NONE;

    /** The run's {@code simulation.disabledActions}; none unless the creature actor sets it. */
    public void setDisabledActions(DisabledActions disabledActions) {
        this.disabledActions = disabledActions;
    }

    /** The per-JVM scene models; needed only when {@code sceneShadowModels} is set (the creature actor resolves it then). */
    public void setSceneModelExtension(SceneModelExtension.Impl ext) {
        this.sceneExt = ext;
    }

    @Override
    public void preStart() throws Exception {
        super.preStart();
        memorySystem = creature.memory();

        // One generator per random stream, each derived from the run seed and this creature's
        // key, so a creature's draws do not depend on how many creatures or filters exist (#95).
        wanderRandom = new Random(Seeds.derive(rootSeed, "creature", id.key, "wander"));
        commitRandom = new Random(Seeds.derive(rootSeed, "creature", id.key, "commit"));

        if (learningSettings.isFocalDriveEnabled()) {
            FocusTracker.Params defaults = FocusTracker.Params.defaults();
            focusTracker = new FocusTracker(new FocusTracker.Params(learningSettings.getFocusThetaOn(),
                    learningSettings.getFocusThetaOff(), defaults.delta(), defaults.thetaCrit(), defaults.tMax(),
                    defaults.resumeWindow(), defaults.hStar(), defaults.scale()));
        }

        // When mlExt is null (e.g. TestingCreature), the WORLD_MODEL filter is silently
        // disabled regardless of LearningSettings. Other filters still respect settings.
        boolean worldModelAvailable = mlExt != null && learningSettings.isFilterEnabled(ActionSelectionType.WORLD_MODEL);
        if (worldModelAvailable) {
            contract = ModelContract.load(mlExt.modelDir());
            worldModelEngine = new WorldModelEngine(mlExt, id.key);
        }

        String shadowModels = learningSettings.getSceneShadowModels();
        if (!shadowModels.isBlank()) {
            if (sceneExt == null) throw new IllegalStateException("sceneShadowModels is set but no SceneModelExtension was given");
            sceneShadow = new SceneShadow(sceneExt, id.key,
                    Arrays.stream(shadowModels.split(",")).map(String::trim).filter(model -> !model.isEmpty()).toList());
        }

        if (learningSettings.getPlanner() != null) {
            if (sceneExt == null) throw new IllegalStateException("planner is set but no SceneModelExtension was given");
            planner = new ScenePlanner(sceneExt, learningSettings.getPlanner(), Seeds.derive(rootSeed, "creature", id.key, "planner"),
                    disabledActions);
        }

        List<ActionFilter> filterList = new ArrayList<>();
        // Innate emotion→action coupling runs first as a coarse prior (soft, pass-through when empty),
        // so e.g. a hungry creature pursues EAT/APPROACH instead of SLEEP before the learned filters.
        if (learningSettings.isActionTendencyEnabled()) {
            filterList.add(new ActionTendencyFilter(learningSettings.getActionTendencies()));
        }
        // Issue #104: the arbiter replaces the legacy filters (validated away in LearningSettings) and keeps
        // the pre-filters that still apply. Its random stream exists only in this mode.
        if (learningSettings.isArbiterSelector()) {
            if (learningSettings.isFilterEnabled(ActionSelectionType.TARGET_DISTANCE)) {
                filterList.add(new TargetDistanceFilter());
            }
            // Controllers cheapest first. A3 adds the episodic one (#113); A5 is A3 with the positional rule (#116).
            List<Arbiter.Controller> controllers = new ArrayList<>();
            controllers.add(new Arbiter.Controller(Arbiter.ControllerType.OPERANT, creature.operantStore()));
            if (learningSettings.isEpisodicEstimatorEnabled()) {
                controllers.add(new Arbiter.Controller(Arbiter.ControllerType.EPISODIC, creature.episodicStore()));
            }
            arbiterSelection = new ArbiterActionSelector(filterList, new Arbiter(
                    controllers,
                    withThetaEpsilon(Arbiter.Params.defaults(), learningSettings.getArbiterTheta(), learningSettings.getArbiterEpsilon()),
                    new Random(Seeds.derive(rootSeed, "creature", id.key, "arbiter")),
                    learningSettings.isArbiterFixedOrder() ? Arbiter.Mode.FIXED_ORDER : Arbiter.Mode.ARBITRATION,
                    learningSettings.getArbiterStopRule() == LearningSettings.ArbiterStopRule.WHOLE_DRAW
                            ? Arbiter.StopRule.WHOLE_DRAW : Arbiter.StopRule.TOP_TWO));
            actionSelection = arbiterSelection;
            return;
        }
        for (ActionSelectionType type : LearningSettings.MASTER_FILTER_ORDER) {
            if (!learningSettings.isFilterEnabled(type)) continue;
            switch (type) {
                case TARGET_DISTANCE -> filterList.add(new TargetDistanceFilter());
                case AFFORDANCE      -> {
                    affordanceFilter = new ActionProbabilityFilter(creature.operantConditioning(),
                            new Random(Seeds.derive(rootSeed, "creature", id.key, "affordanceFilter")));
                    filterList.add(affordanceFilter);
                }
                case MEMORY          -> {
                    memoryFilter = new MemoryFilter(memorySystem,
                            new Random(Seeds.derive(rootSeed, "creature", id.key, "memoryFilter")));
                    filterList.add(memoryFilter);
                }
                case WORLD_MODEL     -> {
                    if (worldModelAvailable) {
                        worldModelFilter = new WorldModelFilter(worldModelEngine, contract);
                        filterList.add(worldModelFilter);
                        if (wmFilterRef != null) wmFilterRef.set(worldModelFilter);
                    }
                }
                case RANDOM          -> filterList.add(new RandomFilter(new Random(Seeds.derive(rootSeed, "creature", id.key, "randomFilter"))));
                default              -> logger.warning("FullAppraisal: unknown filter type " + type + ", skipping");
            }
        }
        actionSelection = new FilterBasedActionSelector(filterList);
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
                case NeuromodulatorState nm -> onNeuromodulatorState(nm);
                case EndocrineState es      -> onEndocrineState(es);
                case EmotionalStimulus em   -> onEmotionalStimulus(em);
                default                     -> {}
            }
        }
    }

    /**
     * Caches the latest tonic neuromodulator snapshot from {@link NeuromodulatorSystem}.
     *
     * <p>Dopamine modulates the affordance filter's exploration–exploitation balance:
     * high DA increases willingness to sample low-probability actions (exploration).
     * Serotonin biases the same filter toward patience (slows consummatory urgency).
     * Orexin is used in {@link #definePossibleActions} to gate SLEEP out of the action
     * set when the creature is too alert to sleep. All three are eventually-consistent —
     * the snapshot may lag one cognitive cycle behind the true tonic level.
     */
    private void onNeuromodulatorState(NeuromodulatorState nm) {
        daTonic        = nm.dopamineTonic;
        serotoninTonic = nm.serotoninTonic;
        orexinTonic    = nm.orexinTonic;
    }

    /**
     * Receives the HPA-axis broadcast after each cortisol tick.
     *
     * <p>{@link EndocrineSystem} regulates STRESS directly into {@link EmotionalSystem} on
     * every tick, so FullAppraisal does not need to re-apply the stress level — it arrives
     * already encoded in the next {@link EmotionalStimulus} via {@code getMaxArousal()}.
     * The cortisol tonic level is cached here for {@link #encodeInternalState()} so the
     * JEPA internal encoder can condition on HPA-axis state.
     */
    private void onEndocrineState(EndocrineState es) {
        cortisolTonic = es.cortisolTonic;
    }

    /**
     * Core cognitive appraisal cycle: selects an action, manages sleep state, and dispatches
     * the motor command to {@link EffectorCortex}.
     *
     * <p>Ordering is intentional: action selection must see the current neuromodulator tonics
     * (updated by {@link #onNeuromodulatorState} in the same batch before this stimulus),
     * the hysteresis gate enforces minimum sleep duration before action can change, and
     * sleep state updates must happen on the <em>final</em> action after the gate.
     */
    private void onEmotionalStimulus(EmotionalStimulus emotional) {
        cognitiveCycle++;
        memorySystem.tickDecisionCycle();

        Action action = selectAction(emotional);
        action = enforcePlanner(action, emotional);
        action = enforceApproachCommitment(action);
        updateMemory(action, emotional);
        dispatchTediumStimulus(action.type);

        action = enforceHysteresisGate(action, emotional.behaviouralEfficiency);
        sendArbiterMessages(action);
        CorticalStimulus cortical = updateSleepState(action, emotional.behaviouralEfficiency);

        creature.effectorCortex().tell(cortical);
        persistDecision(emotional, cortical, action);
    }

    /**
     * Runs the full action-selection pipeline for the current cognitive cycle.
     *
     * <p>Before selection the JEPA world model (if loaded) is supplied with the creature's
     * current homeostatic state so the internal encoder can condition predictions on it.
     * The affordance and memory filters are re-modulated by the latest neuromodulator tonics so
     * neuromodulation influences the exploration-exploitation balance at selection time: dopamine
     * raises the affordance softmax temperature, and makes unexplored objects more attractive to
     * the memory filter.
     * The orexin gate in {@link #definePossibleActions} removes SLEEP from the candidate
     * set when the creature is too alert, ensuring sleep is only possible under genuine
     * sleep pressure.
     */
    private Action selectAction(EmotionalStimulus emotional) {
        if (worldModelFilter != null) {
            worldModelFilter.updateInternalState(encodeInternalState());
        }
        if (learningSettings.isNeuromodulationEnabled()) {
            if (affordanceFilter != null) {
                affordanceFilter.setModulation(daTonic, serotoninTonic);
            }
            if (memoryFilter != null) {
                memoryFilter.setModulation(daTonic);
            }
        }
        List<Action> possibleActions = definePossibleActions(emotional.getPerceptions());
        cycleCandidates = possibleActions;
        Emotion toRegulate = emotionToRegulate(emotional);
        cycleContext = new SelectionContext(toRegulate, cycleLevels, focalDrive, emotional.behaviouralEfficiency);
        Action chosen = actionSelection.selectOne(possibleActions, cycleContext);
        cycleDecision = arbiterSelection == null ? null : arbiterSelection.takeLastDecision().orElse(null);
        return chosen;
    }

    /**
     * The emotion the selection filters regulate this cycle. With {@code focalDriveEnabled} it is
     * the {@link FocusTracker}'s focal drive; while no episode is open (every drive in its
     * equilibrium band) it falls back to the most-aroused emotion, so calm-state behaviour is the
     * same as with the flag off. Records {@link #focalDrive} for persistence.
     */
    private Emotion emotionToRegulate(EmotionalStimulus emotional) {
        focalDrive = null;
        if (focusTracker == null) {
            return emotional.getMaxEmotion();
        }
        Map<String, Double> levels = new HashMap<>();
        emotional.drives.forEach((name, emotion) -> levels.put(name, emotion.getLevel()));
        cycleFocusEvents = focusTracker.update((int) cognitiveCycle, levels);
        cycleLevels = levelVector(levels);
        Optional<String> focal = focusTracker.focalDrive();
        if (focal.isPresent() && emotional.drives.containsKey(focal.get())) {
            focalDrive = focal.get();
        }
        return focalDrive != null ? emotional.drives.get(focalDrive) : emotional.getMaxEmotion();
    }

    /** Issue #110: drive levels in {@link FocusTracker#DRIVES} order; a drive missing from the map is at H*. */
    private static double[] levelVector(Map<String, Double> levels) {
        double[] driveLevels = new double[FocusTracker.DRIVES.size()];
        for (int i = 0; i < driveLevels.length; i++) {
            driveLevels[i] = levels.getOrDefault(FocusTracker.DRIVES.get(i), Constants.MIN_AROUSAL_LEVEL);
        }
        return driveLevels;
    }

    /**
     * Issue #110: sends this cycle's tracker events, then the decision, to the memory system, whose episode
     * buffer sits between the decisions and the valuation of their outcomes. Events go first so a decision
     * is always processed under the focus it was made with. Only when the tracker exists (focalDriveEnabled),
     * so with the flag off nothing is sent.
     */
    private void sendArbiterMessages(Action action) {
        if (focusTracker == null) {
            return;
        }
        // Issue #105: the executed action's estimates, resolved once and shared by the decision record and the
        // persisted arbitration decision. Null outside the arbiter mode, which requires the focus tracker
        // (LearningSettings: ARBITER requires the operant estimator, which requires focalDriveEnabled).
        cycleExecuted = cycleDecision == null ? null
                : ExecutedEstimate.of(cycleDecision, action, candidate -> arbiterSelection.valueOf(candidate, cycleContext));
        // The decision cycle is read from the memory system, the value DecisionRecord and episode_return.step_cycle
        // carry, so the row's cycle is the join key by construction and not by two counters staying equal.
        int cycle = (int) memorySystem.currentDecisionCycle();
        cycleDecisionCycle = cycle;
        if (!cycleFocusEvents.isEmpty()) {
            memorySystem.recordFocusEvents(List.copyOf(cycleFocusEvents));
        }
        memorySystem.recordDecision(new DecisionRecord(cycle, action, cycleLevels, focalDrive,
                cycleExecuted != null ? cycleExecuted.deciding().qValue() : Double.NaN));
    }

    /**
     * Records the selected action and its perceptual context in short-term memory.
     *
     * <p>Short-term memory (STM) is the raw episodic buffer that feeds the memory
     * consolidation pipeline during sleep. Each entry stores the action taken, the
     * target perception, the dominant emotion at decision time, and the cognitive cycle
     * counter so episodes can be ordered and replayed by {@link MemoryConsolidator}.
     */
    private void updateMemory(Action action, EmotionalStimulus emotional) {
        ShortTermMemory stm = new ShortTermMemory(
                action.type, action.perception.id, emotional.maxEmotion,
                action.perception, cognitiveCycle);
        memorySystem.addShortTermMemory(stm);

        logger.fine(String.format("FullAppraisal[%s]: selected=%s for=%s angle=%.3f dist=%.1f",
                id, action.type, action.perception.objectType,
                action.perception.angle, action.perception.distance));
    }

    /**
     * Applies the anti-micro-nap hysteresis gate and returns the (possibly overridden) action.
     *
     * <p>Once the creature enters sleep, it must remain asleep for at least
     * {@code MIN_SLEEP_TICKS} cognitive cycles before any wake transition is allowed.
     * Without this gate, the orexin boundary (sleep pressure ≈ 3.5 = gate threshold) is
     * numerically unstable and the creature flickers in and out of sleep every 1–2 cycles,
     * accumulating negligible cholinergic clearing and never actually resting.
     * When the gate overrides the selected action, cortical parameters are recomputed so
     * the motor command correctly reflects the enforced SLEEP posture (speed=0, focus=0).
     */
    /**
     * Approach commitment (off unless {@code approachCommitment > 0}): the standard creature almost never approaches the same
     * object for more than three cycles in a row, which leaves the world model's long rollouts untestable. With probability
     * {@code p}, once the arbiter picks APPROACH on an object, the creature keeps approaching it each following cycle until it
     * reaches contact, the object leaves the candidate set or the maximum is reached. The executed action replaces the arbiter's
     * pick exactly as the sleep gate does, so the executed/chosen bookkeeping is unchanged. In the arbitration table the forced
     * cycles read as executed source OTHER_CANDIDATE (with the sleep lock off there is no other override).
     */
    /**
     * The scene-model planner (off unless {@code planner} is set): the act it takes replaces the arbiter's pick, exactly as the
     * sleep gate and the approach commitment replace it (executed/chosen bookkeeping unchanged; the arbitration row then reads executed
     * source OTHER_CANDIDATE when the planner's act differs). When nothing could be planned the arbiter's pick stands.
     */
    private Action enforcePlanner(Action action, EmotionalStimulus emotional) {
        lastDecision = null;
        if (planner == null || cycleLevels == null) {
            return action;
        }
        List<Perception> perceptions = emotional.getPerceptions();
        PlannerDecision decision = planner.decide(memorySystem.currentDecisionCycle(), perceptions, cycleLevels, cycleCandidates);
        if (decision == null) {
            return action;
        }
        lastDecision = decision;
        for (Action candidate : cycleCandidates) {
            if (candidate.type == decision.action() && candidate.perception == perceptions.get(decision.rank())) {
                return candidate;
            }
        }
        return action;
    }

    private Action enforceApproachCommitment(Action action) {
        double commitment = learningSettings.getApproachCommitment();
        if (commitment <= 0.0) {
            return action;
        }
        if (committedTarget != null) {
            Action forced = null;
            for (Action candidate : cycleCandidates) {
                if (candidate.type == ActionType.APPROACH && committedTarget.equals(candidate.perception.id)) {
                    forced = candidate;
                    break;
                }
            }
            if (forced != null && commitCyclesLeft > 0) {
                commitCyclesLeft--;
                return forced;
            }
            committedTarget = null;
            commitCyclesLeft = 0;
        }
        if (action.type == ActionType.APPROACH && action.perception.id != null && commitRandom.nextDouble() < commitment) {
            committedTarget = action.perception.id;
            commitCyclesLeft = learningSettings.getApproachCommitmentMaxCycles() - 1;
        }
        return action;
    }

    private Action enforceHysteresisGate(Action action, double behaviouralEfficiency) {
        if (action.type != ActionType.SLEEP
                && holdsSleep(learningSettings.isSleepHysteresisEnabled(), sleepEpisode.isActive(), sleepEpisode.dwellTicks)) {
            return new Action(ActionType.SLEEP, action.perception);
        }
        return action;
    }

    /**
     * Whether the anti-micro-nap gate holds a creature in SLEEP: the switch is on, a sleep episode is active and it has not yet
     * lasted {@link Constants#MIN_SLEEP_TICKS} cycles. Pure, so the switch and the boundary are testable without a creature.
     */
    static boolean holdsSleep(boolean hysteresisEnabled, boolean episodeActive, int dwellTicks) {
        return hysteresisEnabled && episodeActive && dwellTicks < Constants.MIN_SLEEP_TICKS;
    }

    /**
     * Updates sleep episode tracking, sends homeostatic clearing signals, and produces
     * the {@link CorticalStimulus} motor command for the final action.
     *
     * <p>On each SLEEP tick a cholinergic clearing signal is batched; the batch is flushed
     * to {@link HomeostaticRegulation} every {@code HOMEO_BATCH_SIZE} ticks (matching
     * PartialAppraisal's metabolic batching rate) to prevent queue starvation. A partial
     * batch is always flushed on wake so no accumulated clearing is lost.
     * On sleep onset a {@link SleepStarted} signal is sent to {@link MemoryConsolidator}
     * to trigger asynchronous adapter training on the background ML thread.
     */
    private CorticalStimulus updateSleepState(Action action, double behaviouralEfficiency) {
        if (action.type == ActionType.SLEEP) {
            sleepEpisode.batchTickCount++;
            if (sleepEpisode.batchTickCount >= Constants.HOMEO_BATCH_SIZE) {
                creature.homeostatic().tell(new CholinergicStimulus(id, nextStimulusId(),
                        sleepEpisode.batchTickCount * Constants.CHOLINERGIC_DELTA));
                sleepEpisode.batchTickCount = 0;
            }
            if (sleepEpisode.onSleepTick(cognitiveCycle)) {
                logger.fine(String.format("FullAppraisal[%s]: SLEEP onset at cycle %d", id, cognitiveCycle));
                creature.memoryConsolidator().tell(new SleepStarted(cognitiveCycle));
            }
        } else if (sleepEpisode.isActive()) {
            if (sleepEpisode.batchTickCount > 0) {
                creature.homeostatic().tell(new CholinergicStimulus(id, nextStimulusId(),
                        sleepEpisode.batchTickCount * Constants.CHOLINERGIC_DELTA));
            }
            logger.fine(String.format("FullAppraisal[%s]: WAKE after %d sleep cycles at cycle %d",
                    id, sleepEpisode.dwellTicks, cognitiveCycle));
            persist(new SleepEpisodeState(id.key, sleepEpisode.onsetCycle, cognitiveCycle, sleepEpisode.dwellTicks));
            sleepEpisode.onWake();
        }

        CorticalStimulus cortical = produceCortical(action, behaviouralEfficiency);
        logger.fine(String.format("FullAppraisal[%s]: cortical angle=%.3f speed=%.3f",
                id, cortical.angle, cortical.speed));
        return cortical;
    }

    /**
     * Persists the decision audit trail: the stimulus-response change record and the
     * chosen-action log entry (includes which filter type made the final selection and,
     * when a world-model filter is active, how long inference took).
     */
    private void persistDecision(EmotionalStimulus emotional, CorticalStimulus cortical, Action action) {
        long inferenceMs = (worldModelFilter != null)
                ? worldModelFilter.getLastInferenceDurationMs() : 0L;
        ChangeStimulusState change = new ChangeStimulusStateBuilder(this, id)
                .buildOneReceivedOneEmitted(emotional, cortical);
        ChosenActionState chosenActionState = new ChosenActionState(change,
                actionSelection.lastSelectionType(), action.type, action.perception.id,
                inferenceMs, focalDrive);
        // Plan A.3: the transition rows join this batch, so their cycle is this cycle's decision cycle.
        List<PersistenceState> batch = new ArrayList<>(List.of(change, chosenActionState));
        if (cycleDecision != null && cycleExecuted != null) {
            // Issue #105: the arbitration row goes in the same batch as the cycle's chosen-action row (#84 atomicity).
            batch.add(ArbitrationDecisionState.of(id.key, arbitrationDecisionSeq++,
                    System.currentTimeMillis(), cycleDecisionCycle, focalDrive, cycleContext.efficiency(),
                    cycleDecision, cycleExecuted, cycleLevels));
        }
        if (learningSettings.isTransitionLoggingEnabled()) {
            transitionRows(emotional, action, batch);
        }
        if (lastDecision != null) {
            ScenePlan plan = lastDecision.plan();
            String reason = lastDecision.reason().code();
            if (plan != null) {
                for (CandidateValue value : plan.values()) {
                    batch.add(new PlannerValueState(id.key, cycleDecisionCycle, value.action().name(), value.rank(), value.value(),
                            value == plan.best(), plan.millis(), false, reason, lastDecision.correlation(), lastDecision.planError(),
                            lastDecision.stillError()));
                }
            } else {
                batch.add(new PlannerValueState(id.key, cycleDecisionCycle, lastDecision.action().name(), lastDecision.rank(),
                        Double.NaN, true, 0.0, true, reason, lastDecision.correlation(), lastDecision.planError(), lastDecision.stillError()));
            }
            planner.record(cycleDecisionCycle, action.type, action.perception.id, cycleLevels);
            lastDecision = null;
        }
        if (sceneShadow != null && cycleLevels != null) {
            batch.addAll(sceneShadow.predict(cycleDecisionCycle, emotional.getPerceptions(), cycleLevels,
                    perception -> actionsForPerception(perception).stream().filter(offered -> !disabledActions.contains(offered.type)).map(perceptionAction -> perceptionAction.type).toList()));
            sceneShadow.record(cycleDecisionCycle, action.type, cycleLevels);
        }
        persist(batch.toArray(new PersistenceState[0]));
        cycleDecision = null;
        cycleExecuted = null;
        persistMemoryDecision();
    }

    /**
     * Plan A.3 (JEPA transition log): this cycle's {@code decision_steps} row and one {@code decision_percepts} row per
     * perception of the candidate set, appended to the decision's batch. The cycle is {@link #cycleDecisionCycle},
     * which sendArbiterMessages sets this cycle; the flag requires the focus tracker, which is what runs it.
     */
    private void transitionRows(EmotionalStimulus emotional, Action action, List<PersistenceState> batch) {
        long cycle = cycleDecisionCycle;
        List<Perception> candidates = emotional.getPerceptions();
        int executedRank = -1;   // the entry of the candidate set the executed act used (the same object, not an equal one)
        for (int i = 0; i < candidates.size(); i++) {
            if (candidates.get(i) == action.perception) { executedRank = i; break; }
        }
        batch.add(new DecisionStepState(id.key, cycle, action.type.name(),
                action.getTarget() != null ? action.getTarget().name() : null,
                action.perception.id, cycleLevels, focalDrive, executedRank));
        for (int rank = 0; rank < candidates.size(); rank++) {
            Perception candidate = candidates.get(rank);
            WorldObjectType type = candidate.objectType.getOrElse(null);
            // Contact as EngramKeyEncoder derives it: not the creature itself, and within the object's contact distance.
            boolean contact = type != null && !(type instanceof Self) && candidate.distance <= contactDistance(type);
            batch.add(new DecisionPerceptState(id.key, cycle, rank,
                    candidate.id != null ? candidate.id.key : null, candidate.id != null ? candidate.id.sequential : null,
                    type != null ? type.name() : null, candidate.distance, candidate.angle, contact,
                    candidate.state != null ? candidate.state.name() : null));
        }
    }

    /**
     * Logs what the episodic-memory filter had to go on this cycle, if it was consulted at all.
     * {@code takeLastDecision()} clears the record, so a cycle where an earlier filter decided on
     * its own (and memory therefore never ran) writes nothing rather than re-logging a stale one.
     */
    private void persistMemoryDecision() {
        if (memoryFilter == null) return;
        memoryFilter.takeLastDecision().ifPresent(decision -> persist(new MemoryDecisionState(
                id.key, memoryDecisionSeq++, System.currentTimeMillis(),
                memorySystem.currentDecisionCycle(),
                decision.engramWindow(), decision.candidates(), decision.objects(), decision.scored(), decision.returned(),
                decision.winningScore(), decision.runnerUpScore(), decision.decided(),
                decision.objectType(), decision.target())));
    }

    private static final class SleepEpisode {
        boolean active = false;
        int dwellTicks = 0;
        long onsetCycle = 0L;
        int batchTickCount = 0;

        boolean isActive() { return active; }

        /** Returns true on the first tick (onset); increments dwellTicks on subsequent ticks. */
        boolean onSleepTick(long currentCycle) {
            if (!active) {
                active = true;
                dwellTicks = 0;
                onsetCycle = currentCycle;
                return true;
            }
            dwellTicks++;
            return false;
        }

        void onWake() {
            active = false;
            dwellTicks = 0;
            batchTickCount = 0;
        }
    }

    /**
     * Converts the selected action into a motor command ({@link CorticalStimulus}).
     *
     * <p>Speed and focus defaults are scaled by behavioural efficiency (Yerkes-Dodson),
     * clamped to {@code [MIN_STEP, MAX_STEP]} and {@code [MIN_VISION_FIELD_OPENING,
     * MAX_VISION_FIELD_OPENING]}. Each action type then overrides the defaults as needed:
     * APPROACH narrows focus linearly with proximity (attentional narrowing feedback loop);
     * SLEEP sets speed=0 and focus=0 (eye closed) while holding the current heading;
     * EAT locks on the target at contact.
     *
     * <p>The angle is an <em>absolute</em> world bearing in every branch, never a relative
     * turn - so a branch that wants "keep facing where I am facing" has to say so explicitly.
     */
    private CorticalStimulus produceCortical(Action action, double behaviouralEfficiency) {
        Perception perception = action.perception;
        double defaultFocus = Math.max(Constants.MAX_VISION_FIELD_OPENING * behaviouralEfficiency, Constants.MIN_VISION_FIELD_OPENING);
        double defaultSpeed = Math.max(Constants.MAX_STEP * behaviouralEfficiency, Constants.MIN_STEP);

        return switch (action.type) {
            case AVOID ->
                // 45° offset from target direction (pass by, not head-on)
                cortical(action, perception.angle + Math.PI / 4, defaultFocus, defaultSpeed);

            case ESCAPE ->
                // run directly away from threat
                cortical(action, perception.angle + Math.PI, defaultFocus, defaultSpeed);

            case APPROACH -> {
                // Narrow focus as creature nears target; wide field at max range, locked at contact.
                double focus = Constants.MIN_VISION_FIELD_OPENING
                        + (Constants.MAX_VISION_FIELD_OPENING - Constants.MIN_VISION_FIELD_OPENING)
                        * Math.min(perception.distance / Constants.DEFAULT_VISION_FIELD_RADIUS, 1.0);
                yield cortical(action, perception.angle, focus, defaultSpeed);
            }

            case EAT ->
                cortical(action, perception.angle, Constants.MIN_VISION_FIELD_OPENING, 0);

            case WANDER ->
                // symmetric random turn ±MAX_ROTATE_ANGLE degrees around the CURRENT HEADING.
                // perception.angle is the bearing to the perceived object, so turning around it
                // made WANDER walk toward whatever the creature was looking at: next to an
                // uneatable apple (EAT probability learned down to 0) it could never leave
                // (issue #97: position spread ~10 px for the last 60% of life).
                cortical(action,
                        creature.getVisionFieldPosition()
                                + (2 * wanderRandom.nextDouble() - 1) * Math.toRadians(Constants.MAX_ROTATE_ANGLE),
                        defaultFocus, defaultSpeed);

            case OBSERVE ->
                cortical(action, perception.angle, Constants.MAX_VISION_FIELD_OPENING, 0);

            case SLEEP ->
                // focus=0.0: eye closed; gate enforced in Eye.onReceive (< MIN check).
                // Heading is the CURRENT vision-field position, not 0: the angle here is an
                // absolute world bearing (Point.angleAlpha == atan2(dy, dx)), so the literal
                // 0 this used to pass rotated the creature to face due east on every sleep
                // cycle. With speed 0 that never showed up as movement, but it is applied -
                // it reached the eye as setVisionFieldPosition(0) and was visible in the UI
                // as a snap to the right, measured at 78% of frames pegged to a bit-exact
                // 0.0 and 4.3 transitions/s. It also decided where the creature was looking
                // on waking, biasing first perception eastward. Sleeping should not steer.
                cortical(action, creature.getVisionFieldPosition(), 0.0, 0);

            // TURN, TOUCH, PLAY are not yet wired into action selection; fall back to defaults.
            default -> cortical(action, perception.angle, defaultFocus, defaultSpeed);
        };
    }

    private CorticalStimulus cortical(Action action, double angle, double focus, double speed) {
        return new CorticalStimulus(this.id, nextStimulusId(), action.type, action.perception.id, angle, focus, speed);
    }

    /**
     * Emits a {@link TediumStimulus} to regulate the tedium affect based on the selected action.
     *
     * <p>This pathway is only active when the neuromodulator loop is <em>disabled</em>.
     * When neuromodulation is on, tedium is regulated by dopamine absence in
     * {@link NeuromodulatorSystem} — re-applying it here would double-count the effect.
     * WANDER relieves tedium (novelty); OBSERVE increases it (passive fixation); all
     * other non-sleep actions apply a mild idle rate. Nothing is sent when tedium is not active.
     *
     * @deprecated tedium is deprecated for now; curiosity-driven exploration may replace it.
     */
    @Deprecated
    private void dispatchTediumStimulus(ActionType selectedAction) {
        if (!activeEmotions.contains(Constants.TEDIUM)) return;
        if (learningSettings.isNeuromodulatorLoopActive()) return;
        if (selectedAction == ActionType.SLEEP) return;

        double delta = switch (selectedAction) {
            case WANDER  -> -Constants.TEDIUM_WANDER_RELIEF;
            case OBSERVE ->  Constants.TEDIUM_OBSERVE_RATE;
            default      ->  Constants.TEDIUM_IDLE_RATE;
        };

        creature.homeostatic().tell(new TediumStimulus(id, nextStimulusId(), delta, selectedAction));
    }

    /**
     * Encodes the creature's current internal state into a float vector for the JEPA
     * dual-encoder's internal state branch.
     *
     * <p>Feature order is defined by {@code model_contract.json}'s
     * {@code internalStateFeatureOrder} field. Three prefix namespaces are supported:
     * <ul>
     *   <li>{@code ht_*}  — homeostatic drive level from {@link EmotionalSystem}</li>
     *   <li>{@code nm_*}  — neuromodulator tonic (dopamine, serotonin, orexin)</li>
     *   <li>{@code end_*} — endocrine value (cortisol_tonic from HPA axis)</li>
     * </ul>
     * Returns {@code null} when no dual encoder is loaded.
     */
    private float[] encodeInternalState() {
        if (worldModelFilter == null || !contract.hasDualEncoder) return null;
        List<String> featureOrder = contract.internalStateFeatureOrder;
        float[] state = new float[featureOrder.size()];
        for (int i = 0; i < featureOrder.size(); i++) {
            String feature = featureOrder.get(i);
            double raw;
            if (feature.startsWith("ht_")) {
                raw = creature.emotions().getLevel(feature.substring(3));
            } else if (feature.startsWith("nm_")) {
                raw = switch (feature.substring(3)) {
                    case "dopamine"  -> daTonic;
                    case "serotonin" -> serotoninTonic;
                    case "orexin"    -> orexinTonic;
                    default          -> 0.0;
                };
            } else if (feature.startsWith("end_")) {
                raw = switch (feature.substring(4)) {
                    case "cortisol_tonic" -> cortisolTonic;
                    default               -> 0.0;
                };
            } else {
                raw = 0.0;
            }
            // Apply per-feature z-score normalisation if stats are present in the contract.
            if (contract.hMeans != null && contract.hStds != null
                    && i < contract.hMeans.size() && i < contract.hStds.size()) {
                double std = contract.hStds.get(i);
                raw = (raw - contract.hMeans.get(i)) / (std < 1e-6 ? 1e-6 : std);
            }
            state[i] = (float) raw;
        }
        return state;
    }

    private List<Action> definePossibleActions(List<Perception> perceptions) {
        List<Action> actions = new ArrayList<>();
        for (Perception perception : perceptions) {
            actions.addAll(actionsForPerception(perception));
        }
        actions.removeIf(candidate -> disabledActions.contains(candidate.type));
        if (learningSettings.isOrexinEnabled() && orexinTonic >= Constants.OREXIN_SLEEP_GATE_THRESHOLD) {
            actions.removeIf(candidate -> candidate.type == ActionType.SLEEP);
        }
        return actions;
    }

    public static List<Action> actionsForPerception(Perception perception) {
        if (!perception.objectType.isDefined()) {
            return Arrays.asList(
                new Action(ActionType.SLEEP, perception),
                new Action(ActionType.WANDER, perception),
                new Action(ActionType.OBSERVE, perception)
            );
        }
        WorldObjectType type = perception.objectType.get();
        if (type instanceof Self) {
            return Arrays.asList(
                new Action(ActionType.SLEEP, perception),
                new Action(ActionType.WANDER, perception)
            );
        }
        if (perception.distance > contactDistance(type)) {
            return actionsAtDistance(perception);
        }
        return actionsAtContact(perception, type);
    }

    /**
     * Centre-to-centre distance at which the mouth reaches an object. Contact used to be only
     * the detector's {@code TouchStimulus} (distance exactly 0), which a step of up to MAX_STEP
     * can jump straight over once the creature is fast, so EAT stopped being a candidate
     * (issue #96). Anything inside mouth radius plus the object's own radius counts as contact.
     */
    public static double contactDistance(WorldObjectType type) {
        double objectRadius = 0;
        if (type instanceof FruitType fruit) {
            objectRadius = fruit.radius;
        } else if (type instanceof PlantType plant) {
            objectRadius = plant.radius;
        }
        return Constants.DEFAULT_MOUTH_RADIUS + objectRadius;
    }

    public static List<Action> actionsAtDistance(Perception perception) {
        // WANDER is always available so an exploratory (bored-but-content) creature can leave a
        // perceived object and explore, rather than only staring at it (OBSERVE). Kept last so the
        // priority-first filters still see APPROACH first.
        return Arrays.asList(
            new Action(ActionType.APPROACH, perception),
            new Action(ActionType.AVOID, perception),
            new Action(ActionType.SLEEP, perception),
            new Action(ActionType.OBSERVE, perception),
            new Action(ActionType.WANDER, perception)
        );
    }

    public static List<Action> actionsAtContact(Perception perception, WorldObjectType type) {
        // Painful plants (no heal) trigger escape instead of rest.
        ActionType restOrEscape = (type instanceof PlantType && ((PlantType) type).healAmount == 0)
                ? ActionType.ESCAPE : ActionType.SLEEP;
        return Arrays.asList(
            new Action(ActionType.EAT, perception),
            new Action(ActionType.AVOID, perception),
            new Action(restOrEscape, perception),
            new Action(ActionType.WANDER, perception)
        );
    }

    /** The paper's arbiter parameters with the configured theta (default 0.8, so every existing configuration is unchanged). */
    private static Arbiter.Params withThetaEpsilon(Arbiter.Params params, double theta, double epsilon) {
        return new Arbiter.Params(theta, epsilon, params.tau(), params.noveltyScale());
    }
}
