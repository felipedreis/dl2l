package br.cefetmg.lsi.l2l.creature;

import akka.actor.*;

import akka.japi.Creator;
import br.cefetmg.lsi.l2l.cluster.SimulationSettingsExtension;
import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Seeds;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Pair;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.CreatureState;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceExtension;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.arbiter.KalmanOperantEstimator;
import br.cefetmg.lsi.l2l.creature.arbiter.OperantEstimator;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicEstimator;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicStore;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.arbiter.OperantStore;
import br.cefetmg.lsi.l2l.creature.components.*;
import br.cefetmg.lsi.l2l.creature.conditioning.OperantConditioning;
import br.cefetmg.lsi.l2l.creature.conditioning.OperantConditioningActor;
import br.cefetmg.lsi.l2l.creature.actionSelector.WorldModelFilter;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyPredictor;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyPredictors;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.JepaExpectancyPredictor;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystemActor;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.ml.MLServiceExtension;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.creature.ml.MemoryConsolidator;
import br.cefetmg.lsi.l2l.creature.ml.MemoryTraceConsolidator;
import br.cefetmg.lsi.l2l.metrics.MetricsExtension;
import br.cefetmg.lsi.l2l.physics.Arc;
import br.cefetmg.lsi.l2l.physics.CreaturePositioningAttr;
import br.cefetmg.lsi.l2l.stimuli.CognitiveTick;
import scala.concurrent.duration.Duration;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Created by felipe on 02/01/17.
 */
public class CreatureActor implements Creature {

    public static TypedProps<CreatureActor> props(SequentialId id, ActorRef collisionDetector, Point position,
                                                  Point worldBoundaries) {
        return new TypedProps<>(Creature.class,
                (Creator<CreatureActor>) () -> new CreatureActor(id, collisionDetector, position, worldBoundaries, null)
        );
    }

    public static TypedProps<CreatureActor> props(SequentialId id, ActorRef collisionDetector, Point position,
                                                  Point worldBoundaries, LearningSettings learningSettings) {
        return new TypedProps<>(Creature.class,
                (Creator<CreatureActor>) () -> new CreatureActor(id, collisionDetector, position, worldBoundaries, learningSettings)
        );
    }


    private final Logger logger = Logger.getLogger(CreatureActor.class.getName());

    private final Point worldBoundaries;

    private SequentialId id;

    private Map<Class, Pair<SequentialId, ActorRef>> components;

    private EmotionalSystem emotionalSystem;

    private OperantConditioning operantConditioning;

    private ExpectancyPredictor expectancy;

    private MemorySystem memory;
    /** Issue #141 debugging log: ticks so far, carried by each detector query. */
    private long queryTick;

    /** Learning operant table behind a facade; null unless operantEstimatorEnabled. */
    private OperantStore operantStore;
    /** A3/A5: the episodic controller behind a TypedActor facade (written by Valuation, read by FullAppraisal); else null. */
    private EpisodicStore episodicStore;
    /** Issue #110: whether focalDriveEnabled, so episode messages and the death message are sent. */
    private boolean focalDriveInUse;

    private ActorRef consolidator;

    private boolean alive;
    private Point position;
    private double direction;
    private double visionFieldOpening;
    private double visionFieldPosition;
    private double olfactoryFieldRadius;

    private ActorRef collisionDetector;

    private CreatureState state;

    private Cancellable clock;

    /** Set in {@link #init()}; gates the MLServiceExtension lookups here and in {@link #kill()}. */
    private boolean worldModelInUse;

    // null means "inherit global settings from SimulationSettingsExtension"
    private final LearningSettings learningSettings;

    public CreatureActor(SequentialId id, ActorRef collisionDetector, Point position, Point worldBoundaries,
                         LearningSettings learningSettings) {
        this.id = id;
        this.collisionDetector = collisionDetector;
        this.position = position;
        this.worldBoundaries = worldBoundaries;
        this.learningSettings = learningSettings;
    }

    public void init() {
        ActorContext context = TypedActor.context();
        components = new HashMap<>();

        state = new CreatureState(id);
        state.setBornTime(System.currentTimeMillis());

        // Routes through the single per-JVM BDActor (see PersistenceExtension) instead of
        // opening its own connection - avoids a repeat of the "~70-100 separate connections"
        // incident documented there. Async like every other creature write; Holder's
        // pre-extraction Flush (handleRemoveObject/handleFinish) guarantees this lands
        // before data is read back out.
        bd().tell(new PersistenceState[]{state});

        alive = true;
        direction = 0;
        visionFieldOpening = Constants.MIN_VISION_FIELD_OPENING;
        olfactoryFieldRadius = Constants.MIN_OLFACTORY_FIELD_RADIUS;

        final MetricsExtension.Impl metricsExt = MetricsExtension.of(context.system());

        // Resolve effective settings: per-creature override if provided, else global.
        SimulationSettingsExtension.Impl ext = SimulationSettingsExtension.of(context.system());

        final ActiveEmotions activeEmotions = ext.activeEmotions();
        emotionalSystem = TypedActor.get(TypedActor.context())
                .typedActorOf(new TypedProps<>(EmotionalSystem.class,
                        (Creator<EmotionalSystemActor>) () -> new EmotionalSystemActor(activeEmotions)), "emotionalSystem");

        operantConditioning = TypedActor.get(TypedActor.context())
                .typedActorOf(new TypedProps<>(OperantConditioning.class, OperantConditioningActor::new),
                        "operantConditioning");

        // Configured initial drive levels (none by default), set before any component reads them. Every drive is born at
        // MIN_AROUSAL_LEVEL, so the drawn level is reached by adding the difference.
        ext.initialDrives().draw(Seeds.derive(ext.seed(), "initialDrives", id.key))
                .forEach((drive, level) -> emotionalSystem.regulate(drive, level - Constants.MIN_AROUSAL_LEVEL));
        final LearningSettings effective = (learningSettings != null) ? learningSettings : ext.learningSettings();

        // Plan A.3: the BDActor ref for cycle_outcomes, only with transition logging on (null otherwise).
        final ComponentRef transitionSink = effective.isTransitionLoggingEnabled() ? bd() : null;
        memory = TypedActor.get(TypedActor.context())
                .typedActorOf(new TypedProps<>(MemorySystem.class,
                        (Creator<MemorySystemActor>) () -> new MemorySystemActor(id, metricsExt, transitionSink)), "memorySystem");
        // Register under this creature's key so components can find it via learningSettings(id.key).
        ext.configure(id.key, effective);

        // The operant estimator is a TypedActor facade, so Valuation (the writer, one record per outcome) and
        // FullAppraisal (the reader, from #104) share one table. The focal drive is passed with each estimate
        // call, not shared through a reference (#104, Q1); the table ignores it.
        focalDriveInUse = effective.isFocalDriveEnabled();
        if (effective.isOperantEstimatorEnabled()) {
            // WELFORD (default) or the Kalman cell (docs/plans/operant-kalman-and-stop-rule.md): both sit behind the same facade.
            Creator<OperantStore> creator = effective.getOperantKind() == LearningSettings.OperantKind.KALMAN
                    ? () -> new KalmanOperantEstimator()
                    : () -> new OperantEstimator();
            operantStore = TypedActor.get(TypedActor.context())
                    .typedActorOf(new TypedProps<>(OperantStore.class, creator), "operantEstimator");
        }
        // Episodic controller (A3/A5, #111-#116): same facade pattern, for the same reason (single writer Valuation,
        // reader FullAppraisal). The key lambda is the paper's 0.5 unless configured.
        if (effective.isEpisodicEstimatorEnabled()) {
            final double keyLambda = effective.getEpisodicKeyLambda();
            episodicStore = TypedActor.get(TypedActor.context())
                    .typedActorOf(new TypedProps<>(EpisodicStore.class,
                            (Creator<EpisodicEstimator>) () -> new EpisodicEstimator(
                                    new EngramKeyEncoder(keyLambda), HomeostaticValue.defaults())),
                            "episodicEstimator");
        }

        // Expectancy predictor (TypedActor facade — serialises the single writer, Valuation).
        // JEPA mode: JepaExpectancyPredictor reads the WorldModelFilter's per-cycle prediction cache.
        // The filter is created lazily in FullAppraisal's preStart(); the AtomicReference bridges
        // the timing gap — it is null until preStart() fires, causing expected() to return 0.0.
        final ExpectancyMode expMode = effective.getExpectancyMode();
        final AtomicReference<WorldModelFilter> wmFilterRef =
                (expMode == ExpectancyMode.JEPA) ? new AtomicReference<>() : null;
        final Creator<ExpectancyPredictor> expectancyCreator =
                (expMode == ExpectancyMode.JEPA)
                        ? () -> new JepaExpectancyPredictor(wmFilterRef)
                        : () -> ExpectancyPredictors.forMode(expMode);
        expectancy = TypedActor.get(TypedActor.context())
                .typedActorOf(new TypedProps<>(ExpectancyPredictor.class, expectancyCreator),
                        "expectancy");

        if (effective.isConsolidationEnabled()) {
            boolean jepaMode = effective.isFilterEnabled(ActionSelectionType.WORLD_MODEL);
            if (jepaMode) {
                consolidator = context.actorOf(
                        Props.create(MemoryConsolidator.class, () -> new MemoryConsolidator(id.key))
                                .withDispatcher("wm-dispatcher"),
                        "memoryConsolidator");
            } else {
                consolidator = context.actorOf(
                        Props.create(MemoryTraceConsolidator.class, () -> new MemoryTraceConsolidator(id.key))
                                .withDispatcher("wm-dispatcher"),
                        "memoryConsolidator");
            }
        } else {
            consolidator = context.system().deadLetters();
        }

        // Resolved only when something will actually use it. MLServiceExtension's constructor
        // loads the species models through DJL/PyTorch, which costs a native-runtime
        // download on first use and hundreds of MB of memory - pure waste for a run whose
        // filter chain has no WORLD_MODEL, and it is what made an integration test that
        // boots a real creature depend on network access. FullAppraisal already treats a
        // null mlExt as "WORLD_MODEL silently unavailable" (see its preStart), and the
        // JEPA-mode MemoryConsolidator above is only created under the same condition.
        worldModelInUse = worldModelInUse(effective);
        final MLServiceExtension.Impl mlExt = worldModelInUse
                ? MLServiceExtension.of(context.system()) : null;

        // Same rule: the scene models (shadow mode) are touched only when the run asks for them.
        final SceneModelExtension.Impl sceneExt = effective.getSceneShadowModels().isBlank() && effective.getPlanner() == null
                ? null : SceneModelExtension.of(context.system());

        SequentialId componentId = id;
        for (Map.Entry<Class<?>, Function<SequentialId, CreatureComponent>> entry : componentFactories(effective, mlExt, sceneExt, wmFilterRef, ext.seed(), ext.maxDecisionCycles(), activeEmotions, ext.disabledActions()).entrySet()) {
            componentId = componentId.next();
            final SequentialId cid = componentId;
            final Class<?> componentType = entry.getKey();
            final Function<SequentialId, CreatureComponent> factory = entry.getValue();
            Creator<ComponentActor> creator = () -> new ComponentActor(factory.apply(cid));
            ActorRef component = context.actorOf(
                    Props.create(ComponentActor.class, creator).withDispatcher("component-dispatcher"),
                    componentType.getSimpleName().toLowerCase());
            components.put(componentType, new Pair<>(cid, component));
        }

        // Issue #110: the memory system buffers episodes between the arbiter's decisions and their
        // valuation, and sends the closed ones to Valuation.
        if (focalDriveInUse) {
            memory.enableEpisodes(valuation(), effective.isTimeoutZeroesApproach());
        }

        // Issue #79 Phase B: captured while running ON the actor's own thread (init() is
        // itself invoked through the typed-actor proxy - see Holder.java), so this proxy is
        // safe to invoke from the scheduler's thread below; calls through it are dispatched
        // onto the actor's mailbox like any other message, not executed directly on the
        // scheduler thread. See Creature.tick()'s javadoc.
        final Creature self = (Creature) TypedActor.self();

        clock = TypedActor.context().system().scheduler()
                .schedule(Duration.apply(5, TimeUnit.SECONDS),
                        Duration.apply(1000 / Constants.TARGET_CYCLE_HZ, TimeUnit.MILLISECONDS), () -> {
                            logger.fine("Clocking");
                            self.tick();
                        }, TypedActor.context().dispatcher());

        collisionDetector.tell(getPositioningAttr(), ActorRef.noSender());
    }

    /**
     * Whether any subsystem in this configuration reaches the species world model. Every
     * such path - FullAppraisal's WORLD_MODEL filter, the JEPA-mode MemoryConsolidator, and
     * JepaExpectancyPredictor (which reads the filter's prediction cache) - is gated on the
     * WORLD_MODEL filter being enabled, so this single check covers all of them.
     */
    public static boolean worldModelInUse(LearningSettings settings) {
        return settings.isFilterEnabled(ActionSelectionType.WORLD_MODEL);
    }

    private LinkedHashMap<Class<?>, Function<SequentialId, CreatureComponent>> componentFactories(
            LearningSettings effective, MLServiceExtension.Impl mlExt, SceneModelExtension.Impl sceneExt,
            AtomicReference<WorldModelFilter> wmFilterRef, long seed, int maxDecisionCycles, ActiveEmotions activeEmotions,
            DisabledActions disabledActions) {
        LinkedHashMap<Class<?>, Function<SequentialId, CreatureComponent>> factories = new LinkedHashMap<>();
        factories.put(Eye.class,                   Eye::new);
        factories.put(Body.class,                  Body::new);
        factories.put(Mouth.class,                 mouthId -> new Mouth(mouthId, effective.getPain()));
        factories.put(Nose.class,                  Nose::new);
        factories.put(SensoryCortex.class,         SensoryCortex::new);
        factories.put(EffectorCortex.class,        EffectorCortex::new);
        factories.put(PartialAppraisal.class,      id -> new PartialAppraisal(id, effective, maxDecisionCycles));
        factories.put(FullAppraisal.class,         id -> {
            FullAppraisal full = new FullAppraisal(id, effective, mlExt, wmFilterRef, seed);
            full.setSceneModelExtension(sceneExt);
            full.setActiveEmotions(activeEmotions);
            full.setDisabledActions(disabledActions);
            return full;
        });
        factories.put(HomeostaticRegulation.class, id -> new HomeostaticRegulation(id, effective));
        factories.put(Valuation.class,             id -> new Valuation(id, effective));
        factories.put(NeuromodulatorSystem.class,  NeuromodulatorSystem::new);
        factories.put(EndocrineSystem.class,       EndocrineSystem::new);
        return factories;
    }

    /**
     * Issue #110: the change that killed the creature, in {@link FocusTracker#DRIVES} order. Death is
     * the dominant basic drive reaching its lethal ceiling; the deviation pushes that drive to the
     * ceiling, the others are unchanged.
     */
    private double[] lethalDeviation() {
        double[] deviation = new double[FocusTracker.DRIVES.size()];
        int dominant = FocusTracker.DRIVES.indexOf(emotionalSystem.getMaxDriveArousal().getName());
        if (dominant >= 0) {
            deviation[dominant] = Constants.MAX_AROUSAL_LEVEL;
        }
        return deviation;
    }

    public void kill() {
        clock.cancel();
        state.setDeadTime(System.currentTimeMillis());

        // Issue #110: with the focal drive on, Valuation is told of the death and then stopped with a
        // PoisonPill instead of stop(): the component mailbox is FIFO and handles a PoisonPill after the
        // messages ahead of it (ComponentMessageQueue), so CreatureDied is processed before Valuation
        // goes. The lethal deviation reads the emotional system through blocking calls; if that fails the
        // teardown must still run, so a failure only costs the death close-out.
        ActorRef valuation = focalDriveInUse ? components.get(Valuation.class).second : null;
        if (valuation != null) {
            try {
                valuation.tell(
                        new CreatureDied((int) memory.currentDecisionCycle(), lethalDeviation()),
                        ActorRef.noSender());
            } catch (RuntimeException exception) {
                logger.warning("Creature " + id + ": death close-out skipped: " + exception);
            }
        }

        for (Pair<SequentialId, ActorRef> p : components.values()) {
            if (p.second.equals(valuation)) {
                p.second.tell(PoisonPill.getInstance(), ActorRef.noSender());
            } else {
                TypedActor.context().stop(p.second);
            }
        }
        TypedActor.context().stop(consolidator);
        // Only if init() resolved the extension - see its comment there. Calling of() here
        // would otherwise construct (and load) the whole ML service just to release an
        // adapter that was never created.
        if (worldModelInUse) {
            MLServiceExtension.of(TypedActor.context().system()).releaseAdapter(id.key);
        }
        SimulationSettingsExtension.of(TypedActor.context().system()).releaseCreatureSettings(id.key);

        // Same UUID as the birth write above - no upsert semantics (see ArrowIpcBackend's
        // javadoc): this lands as a second, duplicate creature_state row rather than
        // overwriting deadtime in place. Deduped downstream at extraction time, not here -
        // see docs/plans/arrow-ipc-write-path.md PR 2's creatures birth/death dedup.
        bd().tell(new PersistenceState[]{state});

        logger.info("Sending remove order to holder");
        holderActorRef().tell(id, TypedActor.context().self());
        logger.info("Creature " + id + " killed");
    }

    /**
     * Called once per wall-clock tick by the {@code clock} scheduler (see {@code init()}).
     * Two things happen here, and since issue #85 only one of them drives cognition:
     *
     * <p>1. The {@link CognitiveTick} to {@code PartialAppraisal} is the <em>sole</em> driver
     * of the cognitive cycle. That component buffers perception as it arrives and appraises
     * it only when a tick lands, so exactly one cycle runs per tick - which both guarantees
     * a creature alone in empty space still metabolizes, checks death and acts (the liveness
     * property the pre-Phase-B 1Hz keep-alive provided), and pins the cycle rate to
     * {@link Constants#TARGET_CYCLE_HZ}.
     *
     * <p>2. {@link #updatePositioningAttribute()} broadcasts this tick's position/perceptual
     * fields to the collision detector, whose replies flow back through the sensors into
     * PartialAppraisal's buffer. That round trip is asynchronous and can cross nodes, but it
     * no longer <em>triggers</em> cycles of its own - before issue #85 it did, which is why
     * the measured rate ran ~9x nominal and why perception alternated with empty heartbeat
     * cycles at ~66 Hz. Liveness therefore does not depend on the detector being reachable.
     *
     * <p>See this method's declaration on {@link Creature} for why it's routed through the
     * typed-actor proxy.
     */
    @Override
    public void tick() {
        queryTick++;
        componentRef(PartialAppraisal.class).tell(new CognitiveTick(id, id.next()), ActorRef.noSender());
        updatePositioningAttribute();
    }

    private ActorRef holderActorRef() {
        return TypedActor.context().parent();
    }

    @Override
    public ComponentRef holder() {
        return new AkkaComponentRef(holderActorRef());
    }

    private CreaturePositioningAttr getPositioningAttr() {
        return new CreaturePositioningAttr(id,
                componentId(Body.class), componentId(Eye.class), componentId(Nose.class), componentId(Mouth.class),
                TypedActor.context().self(),
                componentRef(Body.class), componentRef(Eye.class), componentRef(Nose.class), componentRef(Mouth.class),
                position, Arc.startAngleFor(visionFieldPosition, visionFieldOpening), visionFieldOpening,
                olfactoryFieldRadius, false, false, queryTick, memory != null ? memory.currentDecisionCycle() : 0);
    }

    private SequentialId componentId(Class componentClass) {
        return components.get(componentClass).first;
    }

    private ActorRef componentRef(Class componentClass) {
        return components.get(componentClass).second;
    }

    private void updatePositioningAttribute() {
        ActorRef self = TypedActor.context().self();
        //logger.info("Updating creature positioning attr of " + self + " to " + collisionDetector);
        collisionDetector.tell(getPositioningAttr(), self);
    }

    private ComponentRef refOf(Class componentClass) {
        return new AkkaComponentRef(components.get(componentClass).second);
    }

    public ComponentRef eye()             { return refOf(Eye.class); }
    public ComponentRef body()            { return refOf(Body.class); }
    public ComponentRef mouth()           { return refOf(Mouth.class); }
    public ComponentRef nose()            { return refOf(Nose.class); }
    public ComponentRef sensoryCortex()   { return refOf(SensoryCortex.class); }
    public ComponentRef effectorCortex()  { return refOf(EffectorCortex.class); }
    public ComponentRef partialAppraisal(){ return refOf(PartialAppraisal.class); }
    public ComponentRef fullAppraisal()   { return refOf(FullAppraisal.class); }
    public ComponentRef homeostatic()     { return refOf(HomeostaticRegulation.class); }
    public ComponentRef valuation()       { return refOf(Valuation.class); }
    public ComponentRef neuromodulators() { return refOf(NeuromodulatorSystem.class); }
    public ComponentRef endocrine()       { return refOf(EndocrineSystem.class); }

    @Override
    public EmotionalSystem emotions() {
        return emotionalSystem;
    }

    @Override
    public OperantConditioning operantConditioning() {
        return operantConditioning;
    }

    @Override
    public ExpectancyPredictor expectancy() {
        return expectancy;
    }

    @Override
    public MemorySystem memory() {
        return memory;
    }

    @Override
    public OperantStore operantStore() {
        return operantStore;
    }

    @Override
    public EpisodicStore episodicStore() {
        return episodicStore;
    }

    @Override
    public ComponentRef memoryConsolidator() {
        return new AkkaComponentRef(consolidator);
    }

    @Override
    public ComponentRef bd() {
        return new AkkaComponentRef(PersistenceExtension.of(TypedActor.context().system()).bdActor());
    }

    public Point getPosition() {
        return position;
    }

    // Issue #79 Phase B: setPosition/setVisionFieldOpening/setVisionFieldPosition/
    // setOlfactoryFieldRadius below update state only - they used to each call
    // updatePositioningAttribute() immediately, which is what made the perception cascade
    // self-perpetuating (every movement/field change re-triggered a full perception round
    // right away, unbounded by anything but dispatcher speed). tick() (driven by the
    // wall-clock `clock` scheduler in init()) is now the sole place that calls
    // updatePositioningAttribute(), so any number of these setters firing within one cycle
    // coalesce into the one positioning send the next tick makes - see
    // docs/plans/issue-79-decouple-biological-clock.md's Phase B section.
    public void  setPosition(Point point) {
        double wrappedX, wrappedY;

        if (point.x > worldBoundaries.x)
            wrappedX = 0;
        else if (point.x < 0)
            wrappedX = worldBoundaries.x;
        else
            wrappedX = point.x;

        if(point.y > worldBoundaries.y)
            wrappedY = 0;
        else if (point.y < 0)
            wrappedY = worldBoundaries.y;
        else
            wrappedY = point.y;

        this.position = new Point(wrappedX, wrappedY);
    }

    public void setVisionFieldOpening(double opening) {
        this.visionFieldOpening = opening;
    }

    public double getVisionFieldOpening() {
        return visionFieldOpening;
    }

    public void setVisionFieldPosition(double arc) {
        this.visionFieldPosition = arc;
    }

    public double getVisionFieldPosition() {
        return visionFieldPosition;
    }

    public void setAlive(boolean alive) {
        this.alive = alive;
        if(!alive)
            kill();
    }

    public boolean isAlive() {
        return alive;
    }

    public void setOlfactoryFieldRadius(double radius) {
        this.olfactoryFieldRadius = radius;
    }

    public double getOlfactoryFieldRadius() {
        return olfactoryFieldRadius;
    }

}
