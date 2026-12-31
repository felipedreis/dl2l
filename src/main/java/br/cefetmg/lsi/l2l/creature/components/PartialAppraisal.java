package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.cluster.settings.PainSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.BehaviouralEfficiencyState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusStateBuilder;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.stimuli.AdrenergicStimulus;
import br.cefetmg.lsi.l2l.stimuli.AnalgesicStimulus;
import br.cefetmg.lsi.l2l.stimuli.AdenosinergicStimulus;
import br.cefetmg.lsi.l2l.stimuli.CognitiveTick;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EndocrineTick;
import br.cefetmg.lsi.l2l.stimuli.NeuromodulatorTick;
import br.cefetmg.lsi.l2l.stimuli.OrexinergicStimulus;
import br.cefetmg.lsi.l2l.stimuli.ProprioceptiveStimulus;
import br.cefetmg.lsi.l2l.stimuli.SerotonergicStimulus;
import br.cefetmg.lsi.l2l.stimuli.Stimulus;
import br.cefetmg.lsi.l2l.world.Self;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Created by felipe on 02/01/17.
 */
public class PartialAppraisal extends CreatureComponent {

    private final LearningSettings learningSettings;
    private CircadianClock circadian;
    private EmotionalSystem emotionalSystem;
    /**
     * Issue #85: perception accumulated since the last {@link CognitiveTick}, appraised as
     * one scene when the next tick lands. Sensory input is state here, not a trigger - see
     * {@link #onReceive} .
     */
    private final List<ProprioceptiveStimulus> perceptBuffer = new ArrayList<>();
    // Accumulated circadian sleep-drive; flushed every HOMEO_BATCH_SIZE cycles (driveRate varies per phase).
    private double accumulatedSleepDrive = 0;
    // Issue #79 Phase B: accumulated dt-weighted hunger drift, flushed alongside sleep drive
    // every HOMEO_BATCH_SIZE cycles - see tickMetabolicPacemaker()'s javadoc.
    private double accumulatedHungerDelta = 0;
    private int    metabolicBatchCycle   = 0;
    private final int maxDecisionCycles;
    private long cognitiveCycles = 0;
    // Issue #79 Phase B: wall-clock timestamp of the previous onReceive, for dt-weighting.
    private long lastTickNanos;
    private LongSupplier nanoClock = System::nanoTime;
    // Nominal cycles of real time that the current cycle covers (1.0 on schedule); set by tickMetabolicPacemaker.
    private double cycleEquivalent = 1.0;

    public PartialAppraisal(SequentialId id, LearningSettings learningSettings) {
        this(id, learningSettings, 0);
    }

    /** {@code maxDecisionCycles}: the creature's life ends after this many cognitive cycles (0 = no cap). */
    public PartialAppraisal(SequentialId id, LearningSettings learningSettings, int maxDecisionCycles) {
        super(id);
        this.learningSettings = learningSettings;
        this.maxDecisionCycles = maxDecisionCycles;
    }

    /** Test seam: the time source of dt-weighting. Call before {@code preStart}. */
    public void useClock(LongSupplier clock) {
        this.nanoClock = clock;
    }

    @Override
    public void preStart() throws Exception {
        super.preStart();
        circadian = learningSettings.isCircadianEnabled() ? new ActiveCircadianClock() : new DisabledCircadianClock();
        emotionalSystem = creature.emotions();
        lastTickNanos = nanoClock.getAsLong();
    }

    /**
     * Issue #85: separates <em>receiving</em> perception from <em>running</em> a cognitive
     * cycle. Proprioceptive input is accumulated into {@link #perceptBuffer} and nothing
     * else happens; a cycle runs only when a {@link CognitiveTick} arrives from
     * {@code CreatureActor}'s wall-clock scheduler, appraising the whole buffer as one
     * scene and clearing it.
     *
     * <p>Before this, every delivery ran a cycle. Since the collision detector's replies
     * arrive independently of the tick, that made the real cycle rate ~9x
     * {@link Constants#TARGET_CYCLE_HZ} and, worse, split the perceptual stream into
     * alternating empty (heartbeat) and non-empty (perception) cycles at ~66 Hz - a
     * stationary object appeared and vanished within milliseconds. Aggregating a whole tick
     * window removes that alternation by construction and makes the
     * {@link #buildEmotionalStimulus} {@code Self} fallback mean what it says: nothing was
     * perceived during this window.
     *
     * <p>Two ticks in one batch (a slow actor, or a dispatcher hiccup) run one cycle, not
     * two. No metabolic time is lost: {@link #tickMetabolicPacemaker}'s {@code
     * cycleEquivalent} weights each cycle by the wall-clock time it actually covered.
     *
     * <p>When {@code learningSettings.isTickGatedCognition()} is false the pre-#85 behaviour
     * is restored - a cycle per delivery, over that delivery's own stimuli. That exists so
     * the p85 experiment can run a baseline arm from the same build as the fixed arm; it is
     * not a supported production mode.
     */
    @Override
    public void onReceive(Object message) {
        @SuppressWarnings("unchecked")
        List<Stimulus> stimuli = message instanceof List<?> list
                ? (List<Stimulus>) list
                : List.of();

        List<ProprioceptiveStimulus> propStimuli = new ArrayList<>();
        boolean ticked = false;
        for (Stimulus stimulus : stimuli) {
            switch (stimulus) {
                case ProprioceptiveStimulus ps -> propStimuli.add(ps);
                case CognitiveTick ct -> ticked = true;
                default -> {}
            }
        }

        if (learningSettings.isTickGatedCognition()) {
            perceptBuffer.addAll(propStimuli);
            if (!ticked) {
                return;
            }
            propStimuli = new ArrayList<>(perceptBuffer);
            perceptBuffer.clear();
        }

        runCognitiveCycle(propStimuli);
    }

    /**
     * One cognitive cycle over {@code propStimuli}, the perception this cycle appraises.
     * Metabolism, neuromodulators and the endocrine tick advance first so action selection
     * sees the current internal state, then the scene is appraised and handed to
     * {@link FullAppraisal}.
     */
    private void runCognitiveCycle(List<ProprioceptiveStimulus> propStimuli) {
        // Direct ground truth for this creature's real cognitive-cycle rate. Since issue #85
        // this increments once per wall-clock tick, so repeated scrapes read back
        // TARGET_CYCLE_HZ directly; it counts cycles, not message deliveries (buffer-only
        // deliveries return before reaching here).
        if (metricsExt != null) {
            metricsExt.incrementCounter("dl2l_creature_cognitive_cycles_total", "creature", id.toString());
        }

        checkDeath();
        AdrenergicStimulus adrenergic = tickMetabolicPacemaker();
        tickNeuromodulators();
        releaseOrexin();
        tickEndocrine();

        EmotionalStimulus emotional = buildEmotionalStimulus(propStimuli);
        sendPainRecovery();
        creature.fullAppraisal().tell(emotional);
        persistCycle(emotional, propStimuli, adrenergic);
    }

    /**
     * Checks whether any basic drive has reached the lethal ceiling and kills the creature if so.
     *
     * <p>Death is a basic-drive deficit (starvation, terminal sleep deprivation, extreme pain).
     * Affects (tedium, stress) are never lethal — they have their own regulatory ceilings.
     * The dominant drive is still used to build the emotional stimulus so FullAppraisal can
     * record the final action before the creature is removed from the simulation.
     */
    private void checkDeath() {
        if (maxDecisionCycles > 0 && ++cognitiveCycles >= maxDecisionCycles) {
            // The cycle cap is a limit of the experiment, not a death of the creature: it ends the life like a death does, once.
            if (metricsExt != null) {
                metricsExt.incrementCounter("dl2l_creature_deaths_total", "cause", "cycle_cap");
            }
            creature.kill();
            return;
        }
        Emotion dominant = emotionalSystem.getMaxDriveArousal();
        if (dominant.getLevel() >= Constants.MAX_AROUSAL_LEVEL) {
            if (metricsExt != null) {
                metricsExt.incrementCounter("dl2l_creature_deaths_total", "cause", dominant.getName());
            }
            creature.kill();
        }
    }

    /**
     * Advances the circadian clock and, every {@code HOMEO_BATCH_SIZE} cognitive cycles,
     * flushes one batched {@link AdrenergicStimulus} (hunger drift) and one
     * {@link AdenosinergicStimulus} (sleep pressure) to HomeostaticRegulation.
     *
     * <p>Sending one stimulus per batch rather than per cycle reduces the message rate
     * from ≈134/s to ≈7/s, preventing the stale-backlog problem where thousands of
     * AdenosinergicStimuli built up ahead of CholinergicStimuli and drove sleep to MAX
     * before clearing could happen. Sleep-drive rate and hunger drift are both accumulated
     * (rather than flushed as one flat {@code DELTA × HOMEO_BATCH_SIZE}) because - issue #79
     * Phase B - each cycle's contribution is now weighted by {@code cycleEquivalent}: the
     * actual wall-clock time elapsed since the last cycle, expressed in units of "how many
     * nominal cycles' worth of time" (exactly 1.0 on-schedule, more if this cycle fired
     * late, less if early - e.g. under GC-thrashing jitter, or because this cycle came from
     * the heartbeat/perception dual path in {@code Creature.tick()}'s javadoc rather than a
     * strict one-cycle-per-tick cadence). This makes the accumulated total depend on real
     * elapsed time, not on how many {@code onReceive} calls happened to fire in that time -
     * at exactly nominal timing the sum after {@code HOMEO_BATCH_SIZE} cycles is bit-for-bit
     * {@code DELTA × HOMEO_BATCH_SIZE}, unchanged from before.
     *
     * @return the {@link AdrenergicStimulus} sent this cycle, or {@code null} if the batch is not yet full
     */
    private AdrenergicStimulus tickMetabolicPacemaker() {
        long now = nanoClock.getAsLong();
        double dtSeconds = (now - lastTickNanos) / 1e9;
        lastTickNanos = now;
        cycleEquivalent = dtSeconds * Constants.TARGET_CYCLE_HZ;

        circadian.tick(dtSeconds);
        double sleepDriveRate = circadian.driveRate();
        if (sleepDriveRate > 0) accumulatedSleepDrive += sleepDriveRate * cycleEquivalent;
        accumulatedHungerDelta += Constants.DELTA * cycleEquivalent;

        if (++metabolicBatchCycle >= Constants.HOMEO_BATCH_SIZE) {
            return flushMetabolicBatch();
        }
        return null;
    }

    /**
     * Sends this cycle's pain recovery to HomeostaticRegulation: {@code rate x cycleEquivalent}, once per cycle, so it follows
     * elapsed time like hunger does. It is sent after the levels for this cycle's decision were read, so a decision sees
     * the pain before this cycle's recovery, whatever the speed of the computer.
     *
     * <p>The level read here only decides whether to send. It may be one cycle old, and it never sets a level: the owner
     * ({@code HomeostaticRegulation}) clamps at the immune threshold. With pain switched off the level stays at its
     * floor, so nothing is sent.
     */
    private void sendPainRecovery() {
        PainSettings pain = learningSettings.getPain();
        if (!pain.recoveryOnClock()) return;
        if (emotionalSystem.getLevel(Constants.PAIN) <= Constants.PAIN_IMMUNE_THRESHOLD) return;
        creature.homeostatic().tell(
                new AnalgesicStimulus(id, nextStimulusId(), pain.recoveryRate() * cycleEquivalent, null, null));
    }

    /**
     * Emits the tonic serotonin signal and the per-cycle neuromodulator reuptake tick.
     *
     * <p>Serotonin encodes global homeostatic satiety: how well-regulated the creature is
     * across all four active drives. High tonic serotonin slows exploratory drive (patience),
     * while low serotonin signals unmet needs and increases urgency. The {@link NeuromodulatorTick}
     * drives passive reuptake (decay) in {@link NeuromodulatorSystem}, keeping tonics bounded
     * even without receptor stimulation.
     */
    private void tickNeuromodulators() {
        if (!learningSettings.isNeuromodulatorLoopActive()) return;
        creature.neuromodulators().tell(
                new SerotonergicStimulus(this.id, nextStimulusId(), computeSatiety()));
        creature.neuromodulators().tell(
                new NeuromodulatorTick(this.id, nextStimulusId(), circadian.phase()));
    }

    /**
     * Releases orexin in inverse proportion to current sleep pressure.
     *
     * <p>Orexin (hypocretin) is the primary wakefulness-promoting neuromodulator. Its tonic
     * level is high when the creature is well-rested (low sleep arousal) and falls as sleep
     * pressure builds. {@link br.cefetmg.lsi.l2l.creature.components.FullAppraisal} uses the
     * orexin tonic to gate SLEEP out of the action set: when orexin ≥
     * {@code OREXIN_SLEEP_GATE_THRESHOLD} the creature is too alert to sleep; the gate opens
     * only when sleep pressure exceeds ≈50% of MAX_AROUSAL.
     */
    private void releaseOrexin() {
        if (!learningSettings.isOrexinEnabled()) return;
        double sleepPressure = emotionalSystem.getLevel(Constants.SLEEP);
        double orexinRelease = Math.max(0.0, 1.0 - sleepPressure / Constants.MAX_AROUSAL_LEVEL);
        creature.neuromodulators().tell(
                new OrexinergicStimulus(this.id, nextStimulusId(), orexinRelease));
    }

    /**
     * Sends the per-cycle pacemaker tick to the HPA-axis (cortisol) subsystem.
     *
     * <p>Each {@link EndocrineTick} carries the current circadian phase so
     * {@link EndocrineSystem} can apply both passive adrenal clearance ({@code cortisol *= DECAY})
     * and circadian-modulated synthesis with saturating negative feedback in one step.
     * Separating the tick from the stressor stimulus ({@link br.cefetmg.lsi.l2l.stimuli.CortisolStimulus})
     * ensures cortisol decays even when no stressor is active, mirroring the biological
     * HPA axis's autonomous circadian rhythm.
     */
    private void tickEndocrine() {
        if (!learningSettings.isEndocrineEnabled()) return;
        creature.endocrine().tell(
                new EndocrineTick(this.id, nextStimulusId(), circadian.phase()));
    }

    /**
     * Converts the batch of proprioceptive stimuli into an {@link EmotionalStimulus} for
     * {@link FullAppraisal}.
     *
     * <p>Each {@link ProprioceptiveStimulus} carries the type, distance, and angle of one
     * visible object. When no objects are perceived the creature is treated as perceiving
     * itself at distance 0 (Mapa's "self-perception" fallback), which keeps the action-
     * selection pipeline alive with WANDER/SLEEP available even in an empty visual field.
     * Behavioural efficiency (Yerkes-Dodson) is computed here because it depends on both
     * the dominant arousal level and the perceptual load (number of objects in view).
     */
    private EmotionalStimulus buildEmotionalStimulus(List<ProprioceptiveStimulus> propStimuli) {
        List<Perception> perceptions = new ArrayList<>();
        for (ProprioceptiveStimulus ps : propStimuli) {
            perceptions.add(new Perception(ps.getObjectType(), ps.getTargetId(),
                    ps.getDistance(), ps.getAngle(), ps.getState()));
        }

        if (perceptions.isEmpty()) {
            double visionFieldAngle = creature.getVisionFieldPosition();
            perceptions.add(new Perception(Self.get(), id.father(), 0, visionFieldAngle));
        }

        Emotion maxEmotion = emotionalSystem.getMaxArousal();
        double behaviouralEfficiency = normalizedBehaviouralEfficiency(maxEmotion.getLevel(), perceptions.size());

        if (metricsExt != null) {
            metricsExt.setGauge("dl2l_creature_arousal", id.toString(), maxEmotion.getLevel());
            // dl2l_creature_arousal alone is the level of whichever emotion is winning, with
            // the winner's identity discarded - so a creature switching from hunger to sleep
            // at the same intensity shows a flat line, and the three losing emotions are
            // invisible. Emit each active emotion under its own tag as well; the max above is
            // then the top of these four curves rather than an unattributable number.
            // All four configurable emotions are reported, also one switched off by
            // simulation.activeEmotions (flat at MIN_AROUSAL_LEVEL); the other five registered
            // ones are deferred or disabled.
            for (String emotion : EmotionalSystemActor.CONFIGURABLE) {
                metricsExt.setGauge("dl2l_creature_emotion_level", id.toString(),
                        "emotion", emotion, emotionalSystem.getLevel(emotion));
            }
        }

        logger.fine(String.format("PartialAppraisal[%s]: arousal=%.3f perceptions=%d behaviouralEfficiency=%.3f",
                id, maxEmotion.getLevel(), perceptions.size(), behaviouralEfficiency));
        perceptions.forEach(perception -> logger.fine(String.format("PartialAppraisal[%s]:   perception type=%s angle=%.3f dist=%.1f",
                id, perception.objectType, perception.angle, perception.distance)));

        // Issue #99: per-drive snapshots for the focus tracker. Copies, because Emotion is mutable
        // and this stimulus crosses to another actor.
        Map<String, Emotion> drives = new LinkedHashMap<>();
        for (String name : EmotionalSystemActor.CONFIGURABLE) {
            Emotion snapshot = new Emotion(name);
            snapshot.setLevel(emotionalSystem.getLevel(name));
            drives.put(name, snapshot);
        }

        return new EmotionalStimulus(this.id, nextStimulusId(), perceptions, maxEmotion, behaviouralEfficiency, drives);
    }

    /**
     * Persists the cognitive cycle's observability records to the database.
     *
     * <p>Three records are written: the emotional change (proprioception → emotional stimulus),
     * the behavioural efficiency snapshot, and — when a metabolic batch was flushed this cycle —
     * the adrenergic change record. The adrenergic record is conditional because batching means
     * most cycles produce no metabolic stimulus.
     */
    private void persistCycle(EmotionalStimulus emotional,
                               List<ProprioceptiveStimulus> propStimuli,
                               AdrenergicStimulus adrenergic) {
        List<Stimulus> rawStimuli = new ArrayList<>(propStimuli);
        ChangeStimulusState changeEmotional = new ChangeStimulusStateBuilder(this, id)
                .buildMultipleReceivedOneEmitted(rawStimuli, emotional);

        BehaviouralEfficiencyState behaviouralState = new BehaviouralEfficiencyState();
        behaviouralState.setBehaviouralEfficiency(emotional.behaviouralEfficiency);
        behaviouralState.setNumberOfObjects(emotional.getPerceptions().size());
        // Issue #85: the pre-fallback count, so an empty sensory field is distinguishable
        // from a single perceived object - both leave numberOfObjects at 1. See the field's
        // javadoc on BehaviouralEfficiencyState.
        behaviouralState.setPerceivedObjects(propStimuli.size());
        behaviouralState.setComplexTask(emotional.getPerceptions().size() >= Constants.COMPLEX_TASK);
        behaviouralState.setChangeStimulusState(changeEmotional);

        if (adrenergic != null) {
            ChangeStimulusState changeAdrenergic = new ChangeStimulusStateBuilder(this, id)
                    .buildOneReceivedOneEmitted(null, adrenergic);
            persist(changeEmotional, changeAdrenergic, behaviouralState);
        } else {
            persist(changeEmotional, behaviouralState);
        }
    }

    private AdrenergicStimulus flushMetabolicBatch() {
        metabolicBatchCycle = 0;
        AdrenergicStimulus adrenergic = new AdrenergicStimulus(this.id, nextStimulusId(), accumulatedHungerDelta);
        accumulatedHungerDelta = 0;
        creature.homeostatic().tell(adrenergic);
        if (accumulatedSleepDrive > 0) {
            creature.homeostatic().tell(
                    new AdenosinergicStimulus(this.id, nextStimulusId(), accumulatedSleepDrive));
            accumulatedSleepDrive = 0;
        }
        return adrenergic;
    }

    /**
     * Serotonergic satiety signal ∈ [0, 1]: the mean depth of the four active drives inside Mapa's
     * homeostatic equilibrium band {@code [MIN_AROUSAL_LEVEL, EQUILIBRIUM_BAND_UPPER]}. Low arousal
     * (well-regulated) → high satiety → tonic serotonin rises (patience/quieting). Unmet needs → 0.
     */
    private double computeSatiety() {
        double span = Constants.EQUILIBRIUM_BAND_UPPER - Constants.MIN_AROUSAL_LEVEL;
        String[] active = {Constants.HUNGER, Constants.SLEEP, Constants.PAIN, Constants.TEDIUM};
        double sum = 0.0;
        for (String drive : active) {
            double depth = (Constants.EQUILIBRIUM_BAND_UPPER - emotionalSystem.getLevel(drive)) / span;
            sum += Math.max(0.0, Math.min(1.0, depth));
        }
        return sum / active.length;
    }

    // Mapa §4.1.4 / Diamond et al. (2006) Yerkes-Dodson curves, normalised to [0, 1]:
    //   Simple task  (0–1 objects): monotonic Eq 4.1 — 16(1−e^{−0.4A}) / 16  (asymptote = 16)
    //   Complex task (≥2 objects):  inverted-U Eq 4.2 — A·(280/49 − (40/49)·A) / 10  (peak = 10 at A*=3.5)
    // Both map into [MIN_STEP, MAX_STEP] via FullAppraisal.
    double normalizedBehaviouralEfficiency(double arousal, int perceptionsCount) {
        if (perceptionsCount < Constants.COMPLEX_TASK) {
            return (16 * (1 - Math.exp(-0.4 * arousal))) / 16.0;
        } else {
            return (arousal * (280.0/49 - (40.0/49) * arousal)) / 10.0;
        }
    }
}
