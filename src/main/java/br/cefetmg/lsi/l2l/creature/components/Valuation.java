package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.CreatureDied;
import br.cefetmg.lsi.l2l.creature.arbiter.ClosedEpisodes;
import br.cefetmg.lsi.l2l.creature.arbiter.ClosedStep;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramWriter;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicEngram;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicStore;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.arbiter.OperantUpdate;
import br.cefetmg.lsi.l2l.creature.arbiter.OperantStore;
import br.cefetmg.lsi.l2l.creature.bd.ActionProbabilityState;
import br.cefetmg.lsi.l2l.creature.bd.EpisodeReturnState;
import br.cefetmg.lsi.l2l.creature.bd.EpisodicEngramState;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusStateBuilder;
import br.cefetmg.lsi.l2l.creature.bd.EngramState;
import br.cefetmg.lsi.l2l.creature.bd.ExpectancyState;
import br.cefetmg.lsi.l2l.creature.bd.OperantUpdateState;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.conditioning.ActionProbability;
import br.cefetmg.lsi.l2l.creature.conditioning.OperantConditioning;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyContext;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyPredictor;
import br.cefetmg.lsi.l2l.creature.memory.Engram;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.memory.ShortTermMemory;
import br.cefetmg.lsi.l2l.stimuli.DopaminergicStimulus;
import br.cefetmg.lsi.l2l.stimuli.EvaluationStimulus;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.List;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Created by felipe on 02/01/17.
 *
 * <p>Reward valuation and learning. When the expectancy loop is enabled (issue #57), Valuation
 * plays the VTA/SNc + striatum role: it computes a reward-prediction error against the
 * {@link ExpectancyPredictor} baseline, emits a phasic {@link DopaminergicStimulus}, and uses the
 * signed/graded RPE to drive both operant conditioning and memory-trace consolidation. When the
 * loop is disabled it keeps the legacy binary-valence behaviour byte-for-byte.
 */
public class Valuation extends CreatureComponent {

    private final LearningSettings learningSettings;

    private OperantConditioning operantConditioning;

    private ExpectancyPredictor expectancy;

    private MemorySystem memorySystem;

    /** Orders {@link ActionProbabilityState} events within a cycle, which can hold several. */
    private long conditioningSeq = 0;
    /** Orders {@link EpisodeReturnState} rows within a creature. */
    private long episodeReturnSeq = 0;

    /** Orders {@link OperantUpdateState} rows within a creature. */
    private long operantUpdateSeq = 0;

    /**
     * The A2 arm's operant table, or null unless operantEstimatorEnabled. It learns per outcome, from the same
     * events that reinforce the legacy table (see {@link #recordOperant}); closed episodes (issue #110, buffered
     * by the memory system and sent here as {@link ClosedEpisodes}) no longer write to it.
     */
    private OperantStore operantStore;

    /**
     * A3/A5: the episodic store and the sink that writes closed episodes into it as engrams (#111), or null unless
     * episodicEstimatorEnabled. Orders {@link EpisodicEngramState} rows within a creature with {@link #engramSeq}.
     */
    private EpisodicStore episodicStore;
    private EngramWriter engramWriter;
    private long engramSeq = 0;

    public Valuation(SequentialId id, LearningSettings learningSettings) {
        super(id);
        this.learningSettings = learningSettings;
    }

    @Override
    public void preStart() throws Exception {
        super.preStart();
        operantConditioning = creature.operantConditioning();
        expectancy = creature.expectancy();
        memorySystem = creature.memory();
        operantStore = creature.operantStore();
        episodicStore = creature.episodicStore();
        if (episodicStore != null) {
            engramWriter = new EngramWriter(new EngramKeyEncoder(learningSettings.getEpisodicKeyLambda()),
                    HomeostaticValue.defaults(), this::storeEngrams);
        }
    }

    @Override
    public void onReceive(Object message) {
        List stimuli = (List) message;

        for (Object aStimuli : stimuli) {

            if (aStimuli instanceof EvaluationStimulus) {

                EvaluationStimulus evaluation = (EvaluationStimulus) aStimuli;

                if (learningSettings.isExpectancyEnabled()) {
                    evaluateWithExpectancy(evaluation);
                } else {
                    evaluateLegacy(evaluation);
                }
                recordOperant(evaluation);

                ChangeStimulusState change = new ChangeStimulusStateBuilder(this, this.id)
                        .buildOneReceivedOneEmitted(evaluation, null);

                persist(change);
            } else {
                onEpisodeMessage(aStimuli);
            }

        }
    }

    /**
     * Issue #110: values the steps the memory system's episode buffer wrote when their episode closed:
     * into the {@code episode_return} table (they no longer touch the operant table). {@link CreatureDied} is the
     * death close-out; the memory system returns the steps synchronously, because this component is
     * stopped right after the message. The episode bookkeeping is an add-on to the reward valuation
     * above and must not take it down, so a failure here is logged and costs only these steps.
     */
    private void onEpisodeMessage(Object message) {
        try {
            switch (message) {
                case ClosedEpisodes closed -> valuateEpisodes(closed.steps());
                case CreatureDied died when learningSettings.isFocalDriveEnabled() ->
                        valuateEpisodes(memorySystem.closeOnDeath(died.cycle(), died.lethalDeviation()));
                default -> {
                }
            }
        } catch (RuntimeException exception) {
            logger.log(Level.WARNING, "Valuation[" + id + "]: episode valuation failed for " + message, exception);
        }
    }

    private void valuateEpisodes(List<ClosedStep> steps) {
        if (steps.isEmpty()) {
            return;
        }
        persistEpisodeReturns(steps);
        if (engramWriter != null) {
            engramWriter.onClosed(steps);
        }
    }

    /** The {@link EngramWriter}'s consumer: into the episodic store (async through the facade), then the table. */
    private void storeEngrams(List<EpisodicEngram> engrams) {
        episodicStore.add(engrams);
        long now = System.currentTimeMillis();
        PersistenceState[] rows = new PersistenceState[engrams.size()];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new EpisodicEngramState(id.key, engramSeq++, now, engrams.get(i));
        }
        persist(rows);
    }

    /**
     * True for the targets the legacy {@code OperantConditioningActor} keeps a cell for: fruit and plant types.
     * Outcomes on the creature itself (cholinergic, tedium, deprivation RPE) are left out, like the legacy table.
     */
    static boolean reinforcesOperantTable(WorldObjectType target) {
        return target instanceof FruitType || target instanceof PlantType;
    }

    /**
     * The one place the operant table learns, for both the legacy and the expectancy path: the sample is the
     * outcome's valence, as in the legacy table and in Mapa (2009, {@code BBCSValuation} +
     * {@code ProbabilityMemory.varyProbability}): +1 if the drive went down, -1 otherwise, including no change
     * (so eating a gray apple, which feeds nothing, is negative). Its size belongs to memory, not to the operant
     * table (docs/plans/arbiter-proposal-review.md, D3). Credited to {@code (target, executedAction)}. A failure here costs only this sample and is logged: it must not take
     * the reward valuation down.
     */
    private void recordOperant(EvaluationStimulus evaluation) {
        if (operantStore == null || !learningSettings.isOperantLearningEnabled()
                || !reinforcesOperantTable(evaluation.type)) {
            return;
        }
        if (!Double.isFinite(evaluation.arousalVariation) || evaluation.executedAction == null) {
            return; // record() rejects it, and a throw inside the facade would restart the actor and wipe the table
        }
        // Kalman cell: the sample is the drive reduction in the common unit (reward = -delta of the regulated drives), so it is
        // comparable with the episodic controller's V(K | H); the Welford table keeps the legacy valence (+1 / -1).
        double sample = learningSettings.getOperantKind() == LearningSettings.OperantKind.KALMAN
                ? -evaluation.arousalVariation
                : (evaluation.arousalVariation < 0 ? 1.0 : -1.0);
        try {
            OperantUpdate update = operantStore.record(evaluation.type, evaluation.executedAction, sample);
            persist(new OperantUpdateState(id.key, operantUpdateSeq++, System.currentTimeMillis(),
                    memorySystem.currentDecisionCycle(), evaluation.type.name(), evaluation.executedAction.name(),
                    sample, update.count(), update.estimate().qValue(), update.estimate().se(), update.estimate().sigma(), update.prior()));
        } catch (RuntimeException exception) {
            logger.log(Level.WARNING, "Valuation[" + id + "]: operant update failed for " + evaluation, exception);
        }
    }

    /** Legacy path: emotion-blind binary valence, magnitude discarded (pre-issue-57 behaviour). */
    private void evaluateLegacy(EvaluationStimulus evaluation) {
        boolean valence = evaluation.arousalVariation < 0;

        logger.fine(String.format("Valuation[%s]: action=%s type=%s arousalVariation=%.3f valence=%s",
                id, evaluation.executedAction, evaluation.type,
                evaluation.arousalVariation, valence ? "positive" : "negative"));

        operantConditioning.varyProbability(evaluation.type, evaluation.executedAction, 1, valence);
        persistConditioning(evaluation.type, evaluation.executedAction, valence ? 1 : -1);

        List<Engram> produced = memorySystem.reinforceWarmTraces(
                evaluation.arousalVariation, memorySystem.currentDecisionCycle());
        persistEngrams(produced);
    }

    /**
     * Expectancy path: RPE = reward - expected, reward = -arousalVariation. Positive RPE means the
     * outcome beat expectation. Note {@code -rpe} is fed to the memory system so that its
     * emotionDelta sign convention (negative = good) is preserved and reduces to the legacy value
     * when {@code expected == 0}.
     */
    private void evaluateWithExpectancy(EvaluationStimulus evaluation) {
        ExpectancyContext ctx = evaluation.expectancyContext;
        double reward = -evaluation.arousalVariation;
        double expected = expectancy.expected(ctx, evaluation.type, evaluation.executedAction);
        double rpe = reward - expected;

        expectancy.observe(ctx, evaluation.type, evaluation.executedAction, reward);

        // Phasic dopamine release carrying the prediction error (the molecule is the message).
        creature.neuromodulators().tell(new DopaminergicStimulus(
                id, nextStimulusId(), rpe, evaluation.type, evaluation.executedAction));

        logger.fine(String.format(
                "Valuation[%s]: action=%s type=%s drive=%s level=%.3f reward=%.3f expected=%.3f rpe=%.3f",
                id, evaluation.executedAction, evaluation.type, ctx.dominantDriveName(),
                ctx.dominantDriveLevel(), reward, expected, rpe));

        // Graded reinforcement: magnitude |rpe|, direction from the sign of the surprise.
        operantConditioning.varyProbability(
                evaluation.type, evaluation.executedAction, Math.abs(rpe), rpe > 0);
        persistConditioning(evaluation.type, evaluation.executedAction,
                rpe > 0 ? Math.abs(rpe) : -Math.abs(rpe));

        List<Engram> produced = memorySystem.reinforceWarmTraces(
                -rpe, memorySystem.currentDecisionCycle());
        persistEngrams(produced);

        persist(new ExpectancyState(id.key, memorySystem.currentDecisionCycle(),
                learningSettings.getExpectancyMode().name(), ctx.dominantDriveName(),
                ctx.dominantDriveLevel(), evaluation.type.name(), evaluation.executedAction,
                expected, reward, rpe));
    }

    /**
     * Snapshots the affected target's whole action-probability table right after it changed —
     * one {@link ActionProbabilityState} per action, all in a single {@code persist(...)} call so
     * the six rows always land in one batch. Called from both evaluation paths: the legacy one
     * writes no {@link ExpectancyState}, so this is the only record of conditioning the
     * legacy-minimal experiment arms produce.
     *
     * <p>Only the evaluated target is written. The other targets' tables are untouched by this
     * event, so re-emitting them would be pure duplication — readers forward-fill instead.
     */
    private void persistConditioning(WorldObjectType target, ActionType reinforced, double delta) {
        List<ActionProbability> probabilities = operantConditioning.getProbabilities(target).orElse(null);
        if (probabilities == null || probabilities.isEmpty()) return;

        long seq = conditioningSeq++;
        long cycle = memorySystem.currentDecisionCycle();
        long now = System.currentTimeMillis();

        PersistenceState[] rows = new PersistenceState[probabilities.size()];
        for (int i = 0; i < probabilities.size(); i++) {
            ActionProbability ap = probabilities.get(i);
            rows[i] = new ActionProbabilityState(id.key, seq, now, cycle, target.name(),
                    ap.getAction(), ap.getProbability(), reinforced, delta);
        }
        persist(rows);
    }

    /**
     * Issue #110: one {@link EpisodeReturnState} per closed step, in one persist call so the batch lands in
     * one BDActor transaction. The steps arrive in decision order from the buffer.
     */
    private void persistEpisodeReturns(List<ClosedStep> steps) {
        long now = System.currentTimeMillis();
        PersistenceState[] rows = new PersistenceState[steps.size()];
        for (int i = 0; i < rows.length; i++) {
            ClosedStep step = steps.get(i);
            double[] driveLevels = step.driveLevels();
            double[] driveReturns = step.driveReturns();
            Perception perception = step.action().perception;
            WorldObjectType target = perception != null ? perception.objectType.getOrElse(null) : null;
            rows[i] = new EpisodeReturnState(id.key, episodeReturnSeq++, now, step.episodeId(), step.drive(),
                    step.closeType().name(), step.cycle(), step.closeCycle() - step.cycle(),
                    step.action().type.name(),
                    target != null ? target.name() : null,
                    perception != null ? perception.distance : Double.NaN, driveLevels, driveReturns, step.bootstrap(), step.value());
        }
        persist(rows);
    }

    private void persistEngrams(List<Engram> produced) {
        for (Engram e : produced) {
            persist(new EngramState(id.key, e.actionType(), e.layCycle(), e.reinforcedCycle(),
                    e.reinforcedCycle() - e.layCycle(), e.eligibility(), e.emotionDelta(),
                    e.perception() != null ? e.perception().objectType.getOrElse(null) : null,
                    e.emotionAtDecision() != null ? e.emotionAtDecision().getName() : null,
                    e.emotionAtDecision() != null ? e.emotionAtDecision().getLevel() : Double.NaN));
        }
    }
}
