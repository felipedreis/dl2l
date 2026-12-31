package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.Seeds;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.ComponentRef;
import br.cefetmg.lsi.l2l.creature.Creature;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.components.*;
import br.cefetmg.lsi.l2l.creature.conditioning.OperantConditioning;
import br.cefetmg.lsi.l2l.creature.conditioning.OperantConditioningActor;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyPredictor;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyPredictors;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystemActor;

import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicEstimator;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicStore;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.arbiter.KalmanOperantEstimator;
import br.cefetmg.lsi.l2l.creature.arbiter.OperantEstimator;
import br.cefetmg.lsi.l2l.creature.arbiter.OperantStore;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single-threaded, no-{@code ActorSystem} implementation of {@link Creature}. Wires
 * every real {@link CreatureComponent} class in-process. Each component owns a
 * {@link BatchingDispatcher} that mirrors {@code ComponentMessageQueue}; outbound
 * references are wrapped in {@link RecordingComponentRef} so tests can observe the
 * stimulus chain. External collaborators (holder, memoryConsolidator, bd) are
 * {@link ExternalSink}s that capture outbound messages.
 *
 * Created and driven through {@link TestingHarness}.
 */
public final class TestingCreature implements Creature {

    private final long seed;
    private final SequentialId id;
    private final Point worldBoundaries;
    private final LearningSettings learningSettings;
    private java.util.function.LongSupplier clock;

    private EmotionalSystem emotionalSystem = new EmotionalSystemActor();
    private ActiveEmotions activeEmotions = ActiveEmotions.ALL;
    private DisabledActions disabledActions = DisabledActions.NONE;
    private final OperantConditioning operantConditioning = new OperantConditioningActor();
    private final MemorySystem memory;
    /** Set for characterisation runs; then the accessors below record what goes through them. */
    private CycleJournal journal;
    private MemorySystem observedMemory;
    private final ExpectancyPredictor expectancy;

    /** Issue #110: in-process operant estimator (no facade in the harness); null unless enabled. */
    private OperantStore operantStore;
    private EpisodicStore episodicStore;

    private Point position;
    private boolean alive;
    private double visionFieldOpening;
    private double visionFieldPosition;
    private double olfactoryFieldRadius;

    // External world stubs
    private final ExternalSink holder = new ExternalSink("holder");
    private final ExternalSink memoryConsolidator = new ExternalSink("memoryConsolidator");
    private final ExternalSink bd = new ExternalSink("bd");

    // One BatchingDispatcher per real CreatureComponent
    private final Map<Class<?>, BatchingDispatcher> dispatchers = new LinkedHashMap<>();
    private final Map<Class<?>, RecordingComponentRef> refs = new LinkedHashMap<>();
    private final Map<Class<?>, CreatureComponent> components = new LinkedHashMap<>();

    private boolean initialised = false;
    private final int maxDecisionCycles;

    public TestingCreature(SequentialId id, Point position, Point worldBoundaries,
                           LearningSettings learningSettings) {
        this(id, position, worldBoundaries, learningSettings, Seeds.fresh());
    }

    /** {@code seed} is the run's root seed: same seed, same random draws per component (issue #95). */
    public TestingCreature(SequentialId id, Point position, Point worldBoundaries,
                           LearningSettings learningSettings, long seed) {
        this(id, position, worldBoundaries, learningSettings, seed, 0);
    }

    /** {@code maxDecisionCycles}: the creature is killed after this many cognitive cycles (0 = no cap). */
    public TestingCreature(SequentialId id, Point position, Point worldBoundaries,
                           LearningSettings learningSettings, long seed, int maxDecisionCycles) {
        this.maxDecisionCycles = maxDecisionCycles;
        this.seed = seed;
        this.id = id;
        this.position = position;
        this.worldBoundaries = worldBoundaries;
        this.learningSettings = learningSettings;
        this.expectancy = ExpectancyPredictors.forMode(learningSettings.getExpectancyMode());
        // Plan A.3: with transition logging on, the memory system writes cycle_outcomes to the same bd sink.
        this.memory = learningSettings.isTransitionLoggingEnabled()
                ? new MemorySystemActor(id, null, bd) : new MemorySystemActor();
    }

    /** {@code simulation.disabledActions} for this creature; call before {@link #init()}. */
    void useDisabledActions(DisabledActions disabled) {
        disabledActions = disabled;
    }

    /** {@code simulation.activeEmotions} for this creature; call before {@link #init()}. */
    void useActiveEmotions(ActiveEmotions active) {
        activeEmotions = active;
        emotionalSystem = new EmotionalSystemActor(active);
    }

    /** The component of this type, for tests that read its private-state accessors. */
    public CreatureComponent component(Class<? extends CreatureComponent> type) {
        return components.get(type);
    }

    /** A fake nanosecond clock for the components that read time; call before {@link #init()}. */
    void useClock(java.util.function.LongSupplier fakeClock) {
        clock = fakeClock;
    }

    /** Records every message and memory call of this creature; call before {@link #init()}. */
    void useJournal(CycleJournal cycleJournal) {
        journal = cycleJournal;
        observedMemory = cycleJournal.tap(memory);
    }

    private ComponentRef observed(String target, ComponentRef ref) {
        return journal == null ? ref : journal.tap(target, ref);
    }

    @Override
    public void init() {
        if (initialised) return;
        initialised = true;
        alive = true;
        visionFieldOpening = Constants.MAX_VISION_FIELD_OPENING;
        olfactoryFieldRadius = Constants.MIN_OLFACTORY_FIELD_RADIUS;

        if (learningSettings.isOperantEstimatorEnabled()) {
            operantStore = learningSettings.getOperantKind() == LearningSettings.OperantKind.KALMAN
                    ? new KalmanOperantEstimator() : new OperantEstimator();
        }
        if (learningSettings.isEpisodicEstimatorEnabled()) {
            episodicStore = new EpisodicEstimator(new EngramKeyEncoder(learningSettings.getEpisodicKeyLambda()),
                    HomeostaticValue.defaults());
        }

        // Instantiate every component and its dispatcher.
        SequentialId cid = id;
        register(cid = cid.next(), new Eye(cid));
        register(cid = cid.next(), new Body(cid));
        register(cid = cid.next(), new Mouth(cid, learningSettings.getPain()));
        register(cid = cid.next(), new Nose(cid));
        register(cid = cid.next(), new SensoryCortex(cid));
        register(cid = cid.next(), new EffectorCortex(cid));
        register(cid = cid.next(), new PartialAppraisal(cid, learningSettings, maxDecisionCycles));
        // FullAppraisal: the species models are loaded only for a run whose filter chain asks for WORLD_MODEL.
        FullAppraisal fullAppraisal = new FullAppraisal(cid.next(), learningSettings,
                learningSettings.isFilterEnabled(ActionSelectionType.WORLD_MODEL)
                        ? br.cefetmg.lsi.l2l.creature.ml.MLServiceExtension.of(sceneSystem()) : null,
                null, seed);
        if (!learningSettings.getSceneShadowModels().isBlank() || learningSettings.getPlanner() != null) {
            fullAppraisal.setSceneModelExtension(br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension.of(sceneSystem()));
        }
        fullAppraisal.setActiveEmotions(activeEmotions);
        fullAppraisal.setDisabledActions(disabledActions);
        register(cid = cid.next(), fullAppraisal);
        register(cid = cid.next(), new HomeostaticRegulation(cid, learningSettings));
        register(cid = cid.next(), new Valuation(cid, learningSettings));
        register(cid = cid.next(), new NeuromodulatorSystem(cid));
        register(cid = cid.next(), new EndocrineSystem(cid));

        if (clock != null) {
            ((Mouth) components.get(Mouth.class)).useClock(clock);
            ((PartialAppraisal) components.get(PartialAppraisal.class)).useClock(clock);
        }

        // Wire each component to the Creature + self-ref.
        components.forEach((cls, component) -> {
            RecordingComponentRef selfRef = refs.get(cls);
            component.init(this, selfRef);
            // Functional tests assert on bdSink() synchronously, right after a single
            // stimulus/tick - production's producer-side persist() buffering (see
            // CreatureComponent.persist(), docs/plans/arrow-ipc-write-path.md W4) would
            // otherwise hold most single-cycle writes back until a much later flush, which
            // this harness has no equivalent trigger for. Passthrough mode here tests the
            // same "does persist() eventually reach bd()" behavior the buffering itself
            // doesn't change; the buffering's own threshold/flush mechanics are covered by
            // CreatureComponentPersistBufferingTest instead.
            component.setPersistBufferThresholdForTesting(0);
        });

        if (learningSettings.isFocalDriveEnabled()) {
            memory.enableEpisodes(refs.get(Valuation.class));
        }
    }

    private void register(SequentialId componentId, CreatureComponent component) {
        Class<?> type = component.getClass();
        BatchingDispatcher dispatcher = new BatchingDispatcher(component);
        RecordingComponentRef ref = new RecordingComponentRef(type.getSimpleName(), dispatcher);
        dispatchers.put(type, dispatcher);
        refs.put(type, ref);
        components.put(type, component);
    }

    BatchingDispatcher dispatcherOf(Class<? extends CreatureComponent> type) {
        return dispatchers.get(type);
    }

    RecordingComponentRef recorderOf(Class<? extends CreatureComponent> type) {
        return refs.get(type);
    }

    Iterable<BatchingDispatcher> allDispatchers() {
        return dispatchers.values();
    }

    public ExternalSink holderSink()             { return holder; }
    public ExternalSink memoryConsolidatorSink() { return memoryConsolidator; }
    public ExternalSink bdSink()                 { return bd; }

    public SequentialId id() { return id; }

    // --- Creature interface ---

    @Override
    public ComponentRef holder() { return holder; }

    @Override
    public ComponentRef eye()             { return refs.get(Eye.class); }
    @Override
    public ComponentRef body()            { return refs.get(Body.class); }
    @Override
    public ComponentRef mouth()           { return refs.get(Mouth.class); }
    @Override
    public ComponentRef nose()            { return refs.get(Nose.class); }
    @Override
    public ComponentRef sensoryCortex()   { return refs.get(SensoryCortex.class); }
    @Override
    public ComponentRef effectorCortex() { return observed("effectorCortex", refs.get(EffectorCortex.class)); }
    @Override
    public ComponentRef partialAppraisal(){ return refs.get(PartialAppraisal.class); }
    @Override
    public ComponentRef fullAppraisal()   { return refs.get(FullAppraisal.class); }
    @Override
    public ComponentRef homeostatic() { return observed("homeostatic", refs.get(HomeostaticRegulation.class)); }
    @Override
    public ComponentRef valuation() { return observed("valuation", refs.get(Valuation.class)); }
    @Override
    public ComponentRef neuromodulators() { return refs.get(NeuromodulatorSystem.class); }

    @Override
    public ComponentRef endocrine()       { return refs.get(EndocrineSystem.class); }

    @Override
    public EmotionalSystem emotions() { return emotionalSystem; }

    @Override
    public OperantConditioning operantConditioning() { return operantConditioning; }

    @Override
    public ExpectancyPredictor expectancy() { return expectancy; }

    @Override
    public MemorySystem memory() { return journal == null ? memory : observedMemory; }

    @Override
    public OperantStore operantStore() { return operantStore; }
    @Override
    public EpisodicStore episodicStore() { return episodicStore; }

    @Override
    public ComponentRef memoryConsolidator() { return observed("memoryConsolidator", memoryConsolidator); }

    @Override
    public ComponentRef bd() { return observed("bd", bd); }

    @Override
    public void kill() {
        alive = false;
        holder.tell(id);
    }

    // No-op: this harness has no collision detector, so nothing drives perception off a
    // real updatePositioningAttribute() send. Cognitive cycles are driven directly by
    // TestingHarness.tick() (draining PartialAppraisal's dispatcher) - see its javadoc.
    @Override
    public void tick() {
    }

    @Override
    public void setAlive(boolean alive) {
        this.alive = alive;
        if (!alive) kill();
    }

    @Override
    public boolean isAlive() { return alive; }

    @Override
    public void setPosition(Point point) {
        double wrappedX, wrappedY;
        if (point.x > worldBoundaries.x)      wrappedX = 0;
        else if (point.x < 0)                  wrappedX = worldBoundaries.x;
        else                                   wrappedX = point.x;
        if (point.y > worldBoundaries.y)      wrappedY = 0;
        else if (point.y < 0)                  wrappedY = worldBoundaries.y;
        else                                   wrappedY = point.y;
        this.position = new Point(wrappedX, wrappedY);
    }

    @Override
    public Point getPosition() { return position; }

    @Override
    public void setVisionFieldOpening(double opening) { this.visionFieldOpening = opening; }
    @Override
    public double getVisionFieldOpening() { return visionFieldOpening; }

    @Override
    public void setVisionFieldPosition(double arc) { this.visionFieldPosition = arc; }
    @Override
    public double getVisionFieldPosition() { return visionFieldPosition; }

    @Override
    public void setOlfactoryFieldRadius(double radius) { this.olfactoryFieldRadius = radius; }
    @Override
    public double getOlfactoryFieldRadius() { return olfactoryFieldRadius; }

    private static akka.actor.ActorSystem sceneSystem;

    /** One actor system for the scene models of the tests that ask for shadow mode. */
    private static synchronized akka.actor.ActorSystem sceneSystem() {
        if (sceneSystem == null) sceneSystem = akka.actor.ActorSystem.create("testing-scene", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        return sceneSystem;
    }
}
