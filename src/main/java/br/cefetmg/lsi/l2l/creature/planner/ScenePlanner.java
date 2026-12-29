package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.PlannerModules;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelScales;
import br.cefetmg.lsi.l2l.creature.ml.SceneModels;

import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The creature's scene-model planner (docs/plans/a6-planner-in-creature.md): when the {@code planner} setting is on, it chooses the
 * action in place of the arbiter ({@code FullAppraisal.enforcePlanner}). Each cycle it either executes the next step of the plan
 * it keeps, while that plan still holds ({@link PlanValidity}), or makes a new plan: a beam search over the scene model's own
 * rollouts ({@link RolloutSearch}), valued by V(K|H) of the predicted drive change, from which it takes the best first
 * (act, target), ties at random ({@link PlanChoice}), and keeps the rest of its best path ({@link KeptPlan}).
 *
 * <p>Models v3/v4 read one slot per object (its first entry); v5/v6 one slot per object with its entries merged and the sense flags
 * ({@code ObjectSceneEncoding}). With v5/v6 a chosen (act, object) is executed on the object's execution entry: its first sight or
 * smell entry by arrival order, else its touch (or self) entry, the entry whose geometry the slot uses; the decision's rank (and the
 * logged {@code planner_values.target_rank}) is that entry's rank.
 *
 * <p>One instance per creature, used on the creature's thread. Any failure switches the planner off for good, and the arbiter's
 * pick stands from then on.
 */
public final class ScenePlanner implements AutoCloseable {

    private static final Logger logger = Logger.getLogger(ScenePlanner.class.getName());

    private final PlannerSettings settings;
    private final int historyLength;
    /** v5/v6: one slot per object with the sense flags; acts are executed on the object's execution entry. */
    private final boolean objectSlots;
    private final SceneModelStep modelStep;
    private final RolloutSearch search;
    private final SceneModelScales scales;
    private final SceneHistory history = new SceneHistory();
    private final Random random;
    private final KeptPlan keptPlan = new KeptPlan();
    private final PlanCost cost = new PlanCost();
    private ReplanCause pendingCause = ReplanCause.FRESH;
    private ActionType issuedAction;
    private SequentialId issuedTarget;
    private boolean failed = false;

    /** Why the next new plan will be made, and the comparison that made the planner drop the earlier one. */
    private record ReplanCause(PlanReason reason, PredictionMatch match) {
        static final ReplanCause FRESH = new ReplanCause(PlanReason.FRESH, PredictionMatch.NONE);

        ReplanCause withReason(PlanReason newReason) {
            return new ReplanCause(newReason, match);
        }
    }

    /** A new plan, with the scene it starts from and the end of its best path. */
    private record MadePlan(ScenePlan plan, PlanNode start, PlanNode bestLeaf) { }

    public ScenePlanner(SceneModelExtension.Impl extension, PlannerSettings settings, long seed) {
        this(extension, settings, seed, DisabledActions.NONE);
    }

    /** With the run's disabled actions, which the planner does not imagine either. */
    public ScenePlanner(SceneModelExtension.Impl extension, PlannerSettings settings, long seed, DisabledActions disabled) {
        this(extension, settings, seed, extension.plannerModules(settings.model()), disabled);
    }

    /** With the modules given: the equivalence test runs the unsplit, unfrozen ones against the planner's own. */
    ScenePlanner(SceneModelExtension.Impl extension, PlannerSettings settings, long seed, PlannerModules modules) {
        this(extension, settings, seed, modules, DisabledActions.NONE);
    }

    private ScenePlanner(SceneModelExtension.Impl extension, PlannerSettings settings, long seed, PlannerModules modules,
            DisabledActions disabled) {
        this.settings = settings;
        boolean windowed = SceneModels.isWindowed(settings.model());
        this.historyLength = SceneModels.historyLength(settings.model());
        this.objectSlots = SceneModels.hasObjectSlots(settings.model());
        this.modelStep = new SceneModelStep(modules, windowed, HomeostaticValue.defaults(), cost);
        this.search = new RolloutSearch(settings, modelStep, cost, disabled);
        this.random = new Random(seed);
        this.scales = extension.scales(settings.model());
    }

    /**
     * What the creature really did this cycle. If it is not what the planner asked for (a gate or another rule overrode it), the
     * kept plan is dropped.
     */
    public void record(long cycle, ActionType executed, SequentialId target, double[] levels) {
        history.record(cycle, executed, levels);
        if (issuedAction != null && (issuedAction != executed || !Objects.equals(issuedTarget, target))) {
            keptPlan.drop();
            pendingCause = pendingCause.withReason(PlanReason.OVERRIDDEN);
        }
        issuedAction = null;
    }

    /** Only for the benchmark and tests that do not run a creature. */
    public void record(long cycle, ActionType executed, double[] levels) {
        history.record(cycle, executed, levels);
    }

    /**
     * The next action: the next step of the kept plan while it holds, otherwise a new plan. Null when nothing could be planned.
     *
     * @param candidates the cycle's candidate set, in rank order
     * @param levels     the drives, in hunger, sleep, pain, tedium order
     * @param possible   the creature's actions this cycle (its affordance rules applied to the real scene)
     */
    public PlannerDecision decide(long cycle, List<Perception> candidates, double[] levels, List<Action> possible) {
        if (failed) return null;
        try {
            if (!keptPlan.isEmpty()) {
                PlannerDecision keptStep = nextKeptStep(candidates, levels, possible);
                if (keptStep != null) return keptStep;
            }
            return newPlan(cycle, candidates, levels);
        } catch (RuntimeException failure) {
            switchOff(failure);
            return null;
        }
    }

    /** The plan for this cycle's scene, or null when nothing could be planned (no object the model knows, or the planner is off). */
    public ScenePlan plan(long cycle, List<Perception> candidates, double[] levels) {
        if (failed) return null;
        try {
            MadePlan made = makePlan(cycle, candidates, levels);
            return made == null ? null : made.plan();
        } catch (RuntimeException failure) {
            switchOff(failure);
            return null;
        }
    }

    /** Where the last plan's time went and how large it was. */
    public PlanCost lastPlanCost() {
        return cost;
    }

    /** The kept plan's next step if it still holds; otherwise drops the plan, remembers why, and returns null. */
    private PlannerDecision nextKeptStep(List<Perception> candidates, double[] levels, List<Action> possible) {
        PlanStep step = keptPlan.next();
        PlanValidity.Check check = PlanValidity.check(step, keptPlan.start(), candidates, levels, possible, scales, settings.correlation());
        if (!check.holds()) {
            keptPlan.drop();
            pendingCause = new ReplanCause(check.dropReason(), check.match());
            return null;
        }
        keptPlan.advance();
        issue(step.action(), step.target());
        PredictionMatch match = check.match();
        return new PlannerDecision(check.targetRank(), step.action(), PlanReason.CACHED, null,
                match.correlation(), match.planError(), match.stillError());
    }

    private PlannerDecision newPlan(long cycle, List<Perception> candidates, double[] levels) {
        MadePlan made = makePlan(cycle, candidates, levels);
        if (made == null) return null;
        ReplanCause cause = pendingCause;
        pendingCause = ReplanCause.FRESH;
        keptPlan.replace(made.start(), made.bestLeaf());
        CandidateValue best = made.plan().best();
        issue(best.action(), candidates.get(best.rank()).id);
        PredictionMatch match = cause.match();
        return new PlannerDecision(best.rank(), best.action(), cause.reason(), made.plan(),
                match.correlation(), match.planError(), match.stillError());
    }

    private MadePlan makePlan(long cycle, List<Perception> candidates, double[] levels) {
        long startNanos = System.nanoTime();
        cost.reset();
        SceneState observed = SceneState.observed(candidates, levels, cycle, history, historyLength, objectSlots);
        if (observed == null) return null;
        PlanNode start = PlanNode.start(observed);
        RolloutSearch.Result result = search.search(start);
        List<CandidateValue> values = PlanChoice.valuesOf(result, observed.objects);
        int bestIndex = PlanChoice.pickBest(values, random);
        PlanNode bestLeaf = PlanChoice.bestLeaf(result.lastLayer(), bestIndex);
        ScenePlan plan = new ScenePlan(values, values.get(bestIndex), (System.nanoTime() - startNanos) / 1e6);
        return new MadePlan(plan, start, bestLeaf);
    }

    /** Remembers what the planner asked for, to notice in {@link #record} when the creature did something else. */
    private void issue(ActionType action, SequentialId target) {
        issuedAction = action;
        issuedTarget = target;
    }

    private void switchOff(RuntimeException failure) {
        failed = true;
        logger.log(Level.WARNING, "ScenePlanner: switched off after a failure", failure);
    }

    @Override
    public void close() {
        modelStep.close();
    }
}
