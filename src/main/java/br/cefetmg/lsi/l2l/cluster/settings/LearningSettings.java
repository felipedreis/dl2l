package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable snapshot of the learning subsystem feature flags loaded from
 * simulation.learningSettings in the simulation config file.
 * Serializable so it can be carried in cluster messages (e.g. CreateCreature).
 */
public class LearningSettings implements Serializable {

    /**
     * Canonical priority order for all known action filters, following Campos et al. (2015)
     * Algorithm 1: {@code Affordances → ∩ActionTendency → excludeIdenticalTargets → Memory → Random}.
     *
     * <p>The mapping is not one-to-one with our filter names. His "Affordances" step is the
     * candidate <em>generator</em> — our {@code CandidateActions} — not our
     * AFFORDANCE filter, which is an operant-conditioning table; in his design the operant
     * mechanism lives <em>inside</em> the Memory step ("LTM is the operant conditioning
     * mechanism"). We keep the two separate so memory's contribution stays measurable
     * (see {@code MemoryDecisionState}), which means his single Memory slot is occupied here by
     * the MEMORY → AFFORDANCE pair: memory picks the object, the operant table picks the action,
     * which is also Mapa's (2009) §5.3.2 division of labour.
     *
     * <p>TARGET_DISTANCE (his {@code excludeIdenticalTargets}) must stay ahead of MEMORY: it keeps
     * only the nearest instance of each (object type, action type), so by the time memory scores
     * per object type there is no ambiguity about which instance it meant.
     *
     * <p>{@code ActionTendencyFilter} is prepended separately in {@code ActionSelectionFactory},
     * gated by its own flag; WORLD_MODEL has no counterpart in either source architecture.
     */
    public static final List<ActionSelectionType> MASTER_FILTER_ORDER = List.of(
            ActionSelectionType.TARGET_DISTANCE,
            ActionSelectionType.MEMORY,
            ActionSelectionType.AFFORDANCE,
            ActionSelectionType.WORLD_MODEL,
            ActionSelectionType.RANDOM
    );

    /**
     * Campos (2006) innate action tendencies: the coarse action set that regulates each active drive.
     * Used by {@code ActionTendencyFilter} to bias action selection by the dominant emotion.
     */
    public static final Map<String, Set<ActionType>> DEFAULT_ACTION_TENDENCIES = Map.of(
            Constants.HUNGER, EnumSet.of(ActionType.EAT, ActionType.APPROACH, ActionType.WANDER),
            Constants.SLEEP,  EnumSet.of(ActionType.SLEEP, ActionType.WANDER),
            Constants.PAIN,   EnumSet.of(ActionType.ESCAPE, ActionType.AVOID, ActionType.WANDER),
            // Boredom drives exploration (WANDER for novelty), not passive staring (OBSERVE): a
            // content-but-bored creature explores rather than fixating on whatever is in view.
            Constants.TEDIUM, EnumSet.of(ActionType.WANDER)
    );

    private final boolean circadianEnabled;
    private final boolean consolidationEnabled;
    private final List<ActionSelectionType> enabledFilters;

    // --- Neuromodulatory expectancy loop (issue #57) — default-off so the baseline is unchanged ---
    private final boolean expectancyEnabled;
    private final ExpectancyMode expectancyMode;
    private final boolean neuromodulationEnabled;

    // --- Innate emotion→action coupling (issue #57) — default-off ---
    private final boolean actionTendencyEnabled;

    // --- Orexin wakefulness gate + cortisol/endocrine system (post-#57) — default-off ---
    private final boolean orexinEnabled;
    private final boolean endocrineEnabled;

    // --- Tick-gated cognition (issue #85) — default-ON, unlike every other flag here ---
    private final boolean tickGatedCognition;

    // --- Focal drive (issue #99) — default-off: filters see the per-cycle most-aroused emotion ---
    private final boolean focalDriveEnabled;

    // --- Operant estimator (A2), fed per outcome by Valuation — default-off; independent of focalDriveEnabled ---
    private final boolean operantEstimatorEnabled;

    // --- Focus tracker thresholds (follow-up to the p107 gate; docs/plans/focus-tracker-theta-config.md) ---
    // Defaults are FocusTracker.Params.defaults(), so every existing configuration is unchanged.
    private final double focusThetaOn;
    private final double focusThetaOff;

    // --- Operant learning switch (p107 untrained-table control) — default ON. Off: the operant table answers the
    // arbiter but is never updated, so it stays at its prior (docs/experiments/p107_operant_recipe.md).
    private final boolean operantLearningEnabled;

    // --- Episodic controller (A3/A5, issues #111-#116) — default-off; needs the arbiter and the focus tracker ---
    private final boolean episodicEstimatorEnabled;
    private final boolean arbiterFixedOrder;
    private final double episodicKeyLambda;

    // --- Per-cycle transition log (docs/plans/jepa-planner-details.md A.3) — default-off; needs the focus tracker ---
    private final boolean transitionLoggingEnabled;

    // --- Sleep hysteresis gate (SleepRegulator.hold) — default ON; off is an experimental control ---
    private final boolean sleepHysteresisEnabled;

    // --- Operant Kalman cell, whole-draw stop rule, APPROACH credit (docs/plans/operant-kalman-and-stop-rule.md).
    // Every default is today's behaviour, so the registered A2/A3/A5 arms reproduce unchanged. ---
    private final OperantKind operantKind;
    private final ArbiterStopRule arbiterStopRule;
    private final boolean timeoutZeroesApproach;
    private final double arbiterTheta;
    private final double arbiterEpsilon;
    private final double approachCommitment;
    private final int approachCommitmentMaxCycles;
    private final String sceneShadowModels;
    private final PlannerSettings planner;
    private final PainSettings pain;

    /** Which learner backs the operant table: the decayed Welford cells (default) or the Kalman cell (plan, section 1). */
    public enum OperantKind { WELFORD, KALMAN }

    /**
     * How the arbiter measures the confidence that stops the consultation: {@code TOP_TWO} compares the two best
     * candidates (default); {@code WHOLE_DRAW} is the probability that the best candidate wins the actual draw (plan, section 2).
     */
    public enum ArbiterStopRule { TOP_TWO, WHOLE_DRAW }

    /** The paper's theta (section 4.5): the decisiveness at which a controller stops the consultation. */
    public static final double DEFAULT_ARBITER_THETA = 0.8;

    /** The paper's epsilon (section 4.5): the probability that the arbiter picks a candidate uniformly (the exploration floor). */
    public static final double DEFAULT_ARBITER_EPSILON = 0.03;

    /** Approach commitment is off unless configured (docs/experiments/a6_approach_recipe.md): a data-generating device, not a behaviour of the standard creature. */
    public static final double DEFAULT_APPROACH_COMMITMENT = 0.0;
    public static final int DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES = 40;

    /**
     * Which mechanism chooses the action (issue #104). {@code FILTER_BASED} is the legacy filter chain;
     * {@code ARBITER} is the uncertainty arbiter over the operant estimator.
     */
    public enum ActionSelectorMode { FILTER_BASED, ARBITER }

    private final ActionSelectorMode actionSelector;

    /**
     * Which innate emotion -> action tendency sets the {@code ActionTendencyFilter} uses (p107 tendency experiment,
     * docs/experiments/p107_tendency_recipe.md). {@code CAMPOS} is the default and dl2l's set since #57 (Campos, ALifeWorld
     * 0.7.5.1: hunger = eat, approach, wander). {@code MAPA} is Mapa's (ALifeWorld 0.9.5, {@code aLife/emotionalSystem/*.java}): every
     * emotion lists approach, avoid, eat, sleep, wander, touch, play ({@code HUNGER_ACTIONS = 7}; escape commented out).
     */
    public enum ActionTendencySet { CAMPOS, MAPA }

    public static final Map<String, Set<ActionType>> MAPA_ACTION_TENDENCIES;
    static {
        EnumSet<ActionType> mapa = EnumSet.of(ActionType.APPROACH, ActionType.AVOID, ActionType.EAT, ActionType.SLEEP,
                ActionType.WANDER, ActionType.TOUCH, ActionType.PLAY);
        MAPA_ACTION_TENDENCIES = Map.of(
                Constants.HUNGER, Collections.unmodifiableSet(EnumSet.copyOf(mapa)),
                Constants.SLEEP,  Collections.unmodifiableSet(EnumSet.copyOf(mapa)),
                Constants.PAIN,   Collections.unmodifiableSet(EnumSet.copyOf(mapa)),
                Constants.TEDIUM, Collections.unmodifiableSet(EnumSet.copyOf(mapa)));
    }

    private final ActionTendencySet actionTendencySet;

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters) {
        this(circadianEnabled, consolidationEnabled, enabledFilters,
                false, ExpectancyMode.DISCRETE, false, false, false, false);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters,
                expectancyEnabled, expectancyMode, neuromodulationEnabled, false, false, false);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters,
                expectancyEnabled, expectancyMode, neuromodulationEnabled, actionTendencyEnabled,
                false, false);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled,
                expectancyMode, neuromodulationEnabled, actionTendencyEnabled, orexinEnabled,
                endocrineEnabled, true);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled,
                expectancyMode, neuromodulationEnabled, actionTendencyEnabled, orexinEnabled,
                endocrineEnabled, tickGatedCognition, false);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled,
                expectancyMode, neuromodulationEnabled, actionTendencyEnabled, orexinEnabled,
                endocrineEnabled, tickGatedCognition, focalDriveEnabled, false);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, ActionSelectorMode.FILTER_BASED);
    }

    /**
     * @throws IllegalArgumentException if {@code actionSelector} is {@code ARBITER} and any of these holds
     *                                  ({@code operantEstimatorEnabled} does not need {@code focalDriveEnabled}:
     *                                  the operant table learns per outcome, not from focus episodes): the operant estimator is off
     *                                  (the arbiter's only controller reads it); {@code enabledFilters} holds a
     *                                  filter other than {@code TARGET_DISTANCE} (the arbiter replaces the rest);
     *                                  neuromodulation is on (tau is a constant, see #104 Q7)
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector,
                FocusTracker.Params.defaults().thetaOn(), FocusTracker.Params.defaults().thetaOff());
    }

    /**
     * @param focusThetaOn  urgency at which a drive opens an episode ({@code FocusTracker.Params.thetaOn})
     * @param focusThetaOff urgency at or below which the focal episode closes as regulated
     * @throws IllegalArgumentException additionally if {@code 0 <= focusThetaOff < focusThetaOn} does not hold
     *                                  (hysteresis: an episode must not close the cycle it opens)
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff, true);
    }

    /**
     * @param operantLearningEnabled false freezes the operant table at its prior (an experimental control); it is only
     *                               meaningful with {@code operantEstimatorEnabled}
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, ActionTendencySet.CAMPOS);
    }

    /** The configuration before the episodic controller (A3/A5): both flags off, key lambda 0.5. */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, false, false, EngramKeyEncoder.DEFAULT_LAMBDA);
    }

    /** Sleep hysteresis on, as before the switch existed. */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder,
                episodicKeyLambda, true);
    }

    /**
     * @param sleepHysteresisEnabled false disables the anti-micro-nap gate that holds a sleeping creature in SLEEP for
     *                               {@code MIN_SLEEP_TICKS} cycles (an experimental control; default true)
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder,
                episodicKeyLambda, sleepHysteresisEnabled, OperantKind.WELFORD, ArbiterStopRule.TOP_TWO, true,
                DEFAULT_ARBITER_THETA);
    }

    /**
     * @param operantKind           the operant learner; {@code KALMAN} needs the operant estimator and the arbiter
     * @param arbiterStopRule       how decisiveness is measured
     * @param timeoutZeroesApproach true (today) zeroes the return of APPROACH steps of a timed-out episode; false keeps every return
     * @param arbiterTheta          decisiveness at which a controller stops the consultation, in [0.5, 1]
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta,
                            boolean transitionLoggingEnabled) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder,
                episodicKeyLambda, sleepHysteresisEnabled, operantKind, arbiterStopRule, timeoutZeroesApproach,
                arbiterTheta, transitionLoggingEnabled, DEFAULT_ARBITER_EPSILON);
    }

    /**
     * @param arbiterEpsilon probability that the arbiter picks a candidate uniformly (exploration floor), in [0, 1]
     *                       ({@link #DEFAULT_ARBITER_EPSILON} unless configured; the JEPA collection run raises it)
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta,
                            boolean transitionLoggingEnabled,
                            double arbiterEpsilon) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder,
                episodicKeyLambda, sleepHysteresisEnabled, operantKind, arbiterStopRule, timeoutZeroesApproach,
                arbiterTheta, transitionLoggingEnabled, arbiterEpsilon,
                DEFAULT_APPROACH_COMMITMENT, DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES);
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta,
                            boolean transitionLoggingEnabled,
                            double arbiterEpsilon,
                            double approachCommitment,
                            int approachCommitmentMaxCycles) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode, neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition, focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff, operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder, episodicKeyLambda, sleepHysteresisEnabled, operantKind, arbiterStopRule, timeoutZeroesApproach, arbiterTheta, transitionLoggingEnabled, arbiterEpsilon, approachCommitment, approachCommitmentMaxCycles, "");
    }

    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta,
                            boolean transitionLoggingEnabled,
                            double arbiterEpsilon,
                            double approachCommitment,
                            int approachCommitmentMaxCycles,
                            String sceneShadowModels) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode, neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition, focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff, operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder, episodicKeyLambda, sleepHysteresisEnabled, operantKind, arbiterStopRule, timeoutZeroesApproach, arbiterTheta, transitionLoggingEnabled, arbiterEpsilon, approachCommitment, approachCommitmentMaxCycles, sceneShadowModels, null);
    }

    /**
     * @param approachCommitment          probability that, after the arbiter picks APPROACH on an object, the creature commits to
     *                                    approaching that same object every following cycle (until contact, until it leaves the
     *                                    candidate set, or {@code approachCommitmentMaxCycles}); 0 = off (default)
     * @param approachCommitmentMaxCycles longest commitment in cycles, at least 1
     * @param sceneShadowModels           comma-separated names of the scene models run in shadow mode (logged next to the decision,
     *                                    the arbiter keeps control; docs/plans/a6-scene-model-in-creature.md), empty = off (default)
     * @param planner                     the scene-model planner that chooses the action instead of the arbiter, or null = off (default)
     * @param pain                        how pain recovers and how contact pain is given; null = {@link PainSettings#DEFAULTS} (the old behaviour)
     */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta,
                            boolean transitionLoggingEnabled,
                            double arbiterEpsilon,
                            double approachCommitment,
                            int approachCommitmentMaxCycles,
                            String sceneShadowModels,
                            PlannerSettings planner,
                            PainSettings pain) {
        this.pain = pain == null ? PainSettings.DEFAULTS : pain;
        this.planner = planner;
        this.sceneShadowModels = sceneShadowModels == null ? "" : sceneShadowModels.trim();
        if (!(approachCommitment >= 0.0 && approachCommitment <= 1.0)) {
            throw new IllegalArgumentException("approachCommitment must be in [0, 1]: " + approachCommitment);
        }
        if (approachCommitmentMaxCycles < 1) {
            throw new IllegalArgumentException("approachCommitmentMaxCycles must be at least 1: " + approachCommitmentMaxCycles);
        }
        this.approachCommitment = approachCommitment;
        this.approachCommitmentMaxCycles = approachCommitmentMaxCycles;
        if (!(arbiterEpsilon >= 0.0 && arbiterEpsilon <= 1.0)) {
            throw new IllegalArgumentException("arbiterEpsilon must be in [0, 1]: " + arbiterEpsilon);
        }
        this.arbiterEpsilon = arbiterEpsilon;
        this.operantKind = operantKind == null ? OperantKind.WELFORD : operantKind;
        this.arbiterStopRule = arbiterStopRule == null ? ArbiterStopRule.TOP_TWO : arbiterStopRule;
        this.timeoutZeroesApproach = timeoutZeroesApproach;
        if (!(arbiterTheta >= 0.5 && arbiterTheta <= 1.0)) {
            throw new IllegalArgumentException("arbiterTheta must be in [0.5, 1]: " + arbiterTheta);
        }
        this.arbiterTheta = arbiterTheta;
        if (this.operantKind == OperantKind.KALMAN
                && !(operantEstimatorEnabled && actionSelector == ActionSelectorMode.ARBITER)) {
            throw new IllegalArgumentException("operantEstimator = KALMAN requires operantEstimatorEnabled and actionSelector = ARBITER");
        }
        if (this.arbiterStopRule == ArbiterStopRule.WHOLE_DRAW && actionSelector != ActionSelectorMode.ARBITER) {
            throw new IllegalArgumentException("arbiterStopRule = WHOLE_DRAW requires actionSelector = ARBITER");
        }
        this.sleepHysteresisEnabled = sleepHysteresisEnabled;
        if (episodicEstimatorEnabled && !(actionSelector == ActionSelectorMode.ARBITER && focalDriveEnabled)) {
            throw new IllegalArgumentException(
                    "episodicEstimatorEnabled requires actionSelector = ARBITER and focalDriveEnabled");
        }
        if (arbiterFixedOrder && !episodicEstimatorEnabled) {
            throw new IllegalArgumentException("arbiterFixedOrder requires episodicEstimatorEnabled");
        }
        if (transitionLoggingEnabled && !focalDriveEnabled) {
            throw new IllegalArgumentException("transitionLoggingEnabled requires focalDriveEnabled");
        }
        this.transitionLoggingEnabled = transitionLoggingEnabled;
        if (!Double.isFinite(episodicKeyLambda) || episodicKeyLambda < 0) {
            throw new IllegalArgumentException("episodicKeyLambda must be finite and non-negative: " + episodicKeyLambda);
        }
        this.episodicEstimatorEnabled = episodicEstimatorEnabled;
        this.arbiterFixedOrder = arbiterFixedOrder;
        this.episodicKeyLambda = episodicKeyLambda;
        this.actionTendencySet = actionTendencySet == null ? ActionTendencySet.CAMPOS : actionTendencySet;
        this.operantLearningEnabled = operantLearningEnabled;
        if (!(focusThetaOff >= 0 && focusThetaOff < focusThetaOn)) {
            throw new IllegalArgumentException("focus thresholds need 0 <= thetaOff < thetaOn, got thetaOn="
                    + focusThetaOn + ", thetaOff=" + focusThetaOff);
        }
        this.focusThetaOn  = focusThetaOn;
        this.focusThetaOff = focusThetaOff;
        ActionSelectorMode mode = actionSelector == null ? ActionSelectorMode.FILTER_BASED : actionSelector;
        if (mode == ActionSelectorMode.ARBITER) {
            if (!operantEstimatorEnabled) {
                throw new IllegalArgumentException("actionSelector = ARBITER requires operantEstimatorEnabled");
            }
            for (ActionSelectionType type : enabledFilters) {
                if (type != ActionSelectionType.TARGET_DISTANCE) {
                    throw new IllegalArgumentException("actionSelector = ARBITER replaces the filter " + type
                            + "; only TARGET_DISTANCE may be enabled");
                }
            }
            if (neuromodulationEnabled) {
                throw new IllegalArgumentException("actionSelector = ARBITER requires neuromodulationEnabled = false");
            }
        }
        this.actionSelector = mode;
        this.circadianEnabled       = circadianEnabled;
        this.consolidationEnabled   = consolidationEnabled;
        this.enabledFilters         = Collections.unmodifiableList(new ArrayList<>(enabledFilters));
        this.expectancyEnabled      = expectancyEnabled;
        this.expectancyMode         = expectancyMode;
        this.neuromodulationEnabled = neuromodulationEnabled;
        this.actionTendencyEnabled  = actionTendencyEnabled;
        this.orexinEnabled          = orexinEnabled;
        this.endocrineEnabled       = endocrineEnabled;
        this.tickGatedCognition     = tickGatedCognition;
        this.focalDriveEnabled      = focalDriveEnabled;
        this.operantEstimatorEnabled = operantEstimatorEnabled;
    }

    /** The 31-argument form, with the old pain behaviour. Kept so existing callers and tests are unchanged. */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta,
                            boolean transitionLoggingEnabled,
                            double arbiterEpsilon,
                            double approachCommitment,
                            int approachCommitmentMaxCycles,
                            String sceneShadowModels,
                            PlannerSettings planner) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder,
                episodicKeyLambda, sleepHysteresisEnabled, operantKind, arbiterStopRule, timeoutZeroesApproach,
                arbiterTheta, transitionLoggingEnabled, arbiterEpsilon, approachCommitment,
                approachCommitmentMaxCycles, sceneShadowModels, planner, PainSettings.DEFAULTS);
    }

    /** The 25-argument form, with the transition log off. Kept so existing callers and tests are unchanged. */
    public LearningSettings(boolean circadianEnabled,
                            boolean consolidationEnabled,
                            List<ActionSelectionType> enabledFilters,
                            boolean expectancyEnabled,
                            ExpectancyMode expectancyMode,
                            boolean neuromodulationEnabled,
                            boolean actionTendencyEnabled,
                            boolean orexinEnabled,
                            boolean endocrineEnabled,
                            boolean tickGatedCognition,
                            boolean focalDriveEnabled,
                            boolean operantEstimatorEnabled,
                            ActionSelectorMode actionSelector,
                            double focusThetaOn,
                            double focusThetaOff,
                            boolean operantLearningEnabled,
                            ActionTendencySet actionTendencySet,
                            boolean episodicEstimatorEnabled,
                            boolean arbiterFixedOrder,
                            double episodicKeyLambda,
                            boolean sleepHysteresisEnabled,
                            OperantKind operantKind,
                            ArbiterStopRule arbiterStopRule,
                            boolean timeoutZeroesApproach,
                            double arbiterTheta) {
        this(circadianEnabled, consolidationEnabled, enabledFilters, expectancyEnabled, expectancyMode,
                neuromodulationEnabled, actionTendencyEnabled, orexinEnabled, endocrineEnabled, tickGatedCognition,
                focalDriveEnabled, operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                operantLearningEnabled, actionTendencySet, episodicEstimatorEnabled, arbiterFixedOrder,
                episodicKeyLambda, sleepHysteresisEnabled, operantKind, arbiterStopRule, timeoutZeroesApproach,
                arbiterTheta, false);
    }

    /** Urgency at which a drive opens an episode (default 2.0). Only read when {@link #isFocalDriveEnabled()}. */
    public double getFocusThetaOn() {
        return focusThetaOn;
    }

    /** Urgency at or below which the focal episode closes as regulated (default 0.5). */
    public double getFocusThetaOff() {
        return focusThetaOff;
    }

    /**
     * Issue #104: which mechanism chooses the action. {@code FILTER_BASED} unless configured otherwise, so the
     * legacy behaviour is unchanged by default.
     */
    public ActionSelectorMode getActionSelector() {
        return actionSelector;
    }

    /** Whether the arbiter chooses the action (issue #104). */
    public boolean isArbiterSelector() {
        return actionSelector == ActionSelectorMode.ARBITER;
    }

    /** Default: all subsystems enabled, full filter chain in canonical order. */
    public LearningSettings() {
        this(true, true, MASTER_FILTER_ORDER);
    }

    public boolean isCircadianEnabled() {
        return circadianEnabled;
    }

    /**
     * Issue #85: whether a cognitive cycle runs once per wall-clock tick over the perception
     * buffered since the previous tick (true, the default and the only supported production
     * setting), or once per message delivery over that delivery's own stimuli (false).
     *
     * <p>False reproduces the pre-#85 behaviour - cycle rate ~9x
     * {@link Constants#TARGET_CYCLE_HZ} and perception alternating with empty heartbeat
     * cycles at ~66 Hz. It exists so the p85 experiment's baseline arm can run from the same
     * build as the fixed arm, keeping the new instrumentation column present in both.
     */
    public boolean isTickGatedCognition() {
        return tickGatedCognition;
    }

    /**
     * Issue #99: whether the emotion passed to the selection filters is the
     * {@code FocusTracker}'s focal drive instead of the per-cycle most-aroused one. While no
     * episode is open the most-aroused emotion is still used, so calm-state behaviour is A0's.
     */
    public boolean isFocalDriveEnabled() {
        return focalDriveEnabled;
    }

    /**
     * Issue #110: whether the operant estimator is created behind a TypedActor facade and fed the
     * values of closed episodes. Always false unless {@link #isFocalDriveEnabled()}.
     */
    /** False only in the untrained-table control: the operant table is read but never updated. Default true. */
    public boolean isOperantLearningEnabled() {
        return operantLearningEnabled;
    }

    /** The operant learner: {@code WELFORD} unless configured. */
    public OperantKind getOperantKind() {
        return operantKind;
    }

    /** How the arbiter measures decisiveness: {@code TOP_TWO} unless configured. */
    public ArbiterStopRule getArbiterStopRule() {
        return arbiterStopRule;
    }

    /** True (today) zeroes the return of APPROACH steps of a timed-out episode; false keeps every step's return. */
    public boolean isTimeoutZeroesApproach() {
        return timeoutZeroesApproach;
    }

    /** The decisiveness at which a controller stops the consultation ({@link #DEFAULT_ARBITER_THETA} unless configured). */
    public double getArbiterTheta() {
        return arbiterTheta;
    }

    /** Probability of committing to an approach once APPROACH is picked (0 = off, the default). */
    public double getApproachCommitment() {
        return approachCommitment;
    }

    /** How pain recovers and how contact pain is given; {@link PainSettings#DEFAULTS} = the old behaviour. */
    public PainSettings getPain() {
        return pain;
    }

    /** The scene-model planner, or null when the arbiter chooses (the default). */
    public PlannerSettings getPlanner() {
        return planner;
    }

    /** Scene models run in shadow mode, comma-separated (empty = off, the default). */
    public String getSceneShadowModels() {
        return sceneShadowModels;
    }

    /** Longest approach commitment in cycles. */
    public int getApproachCommitmentMaxCycles() {
        return approachCommitmentMaxCycles;
    }

    /** The probability that the arbiter picks a candidate uniformly ({@link #DEFAULT_ARBITER_EPSILON} unless configured). */
    public double getArbiterEpsilon() {
        return arbiterEpsilon;
    }

    /** Whether a sleeping creature is held in SLEEP for {@code MIN_SLEEP_TICKS} cycles (true unless configured off). */
    public boolean isSleepHysteresisEnabled() {
        return sleepHysteresisEnabled;
    }

    /** A3: the episodic controller is wired into the arbiter, and closed episodes are written as engrams. */
    public boolean isEpisodicEstimatorEnabled() {
        return episodicEstimatorEnabled;
    }

    /** Plan A.3: per-cycle rows for decision_steps, decision_percepts and cycle_outcomes. Default off; needs the focal drive. */
    public boolean isTransitionLoggingEnabled() {
        return transitionLoggingEnabled;
    }

    /** A5: the arbiter decides by position (episodic with evidence, else operant), not by decisiveness. */
    public boolean isArbiterFixedOrder() {
        return arbiterFixedOrder;
    }

    /** Weight of the internal-state block of the engram key (0.5, the paper's value, unless configured). */
    public double getEpisodicKeyLambda() {
        return episodicKeyLambda;
    }

    public boolean isOperantEstimatorEnabled() {
        return operantEstimatorEnabled;
    }

    /** Whether the expectancy → RPE → dopamine learning loop is active (else legacy binary valence). */
    public boolean isExpectancyEnabled() {
        return expectancyEnabled;
    }

    /** Which symbolic expectancy predictor to instantiate when {@link #isExpectancyEnabled()}. */
    public ExpectancyMode getExpectancyMode() {
        return expectancyMode;
    }

    /** Whether tonic dopamine/serotonin modulate action selection (exploration/patience). */
    public boolean isNeuromodulationEnabled() {
        return neuromodulationEnabled;
    }

    /**
     * Whether the neuromodulator loop is running at all (expectancy produces dopamine, and/or
     * neuromodulation reads tonic levels). When active, the reward-absence tedium model regulates
     * tedium and the legacy action-based tedium drift is suppressed.
     */
    public boolean isNeuromodulatorLoopActive() {
        return expectancyEnabled || neuromodulationEnabled;
    }

    /** Whether the innate ActionTendency prior biases action selection by the dominant emotion. */
    public boolean isActionTendencyEnabled() {
        return actionTendencyEnabled;
    }

    /** Whether the orexin wakefulness gate is active (gates SLEEP out when creature is rested). */
    public boolean isOrexinEnabled() {
        return orexinEnabled;
    }

    /** Whether the cortisol/endocrine system (HPA axis) is active. */
    public boolean isEndocrineEnabled() {
        return endocrineEnabled;
    }

    /** The emotion→action tendency map used when {@link #isActionTendencyEnabled()}. */
    public Map<String, Set<ActionType>> getActionTendencies() {
        return actionTendencySet == ActionTendencySet.MAPA ? MAPA_ACTION_TENDENCIES : DEFAULT_ACTION_TENDENCIES;
    }

    public ActionTendencySet getActionTendencySet() {
        return actionTendencySet;
    }

    public boolean isConsolidationEnabled() {
        return consolidationEnabled;
    }

    /** Returns enabled filters in priority order (a subset of MASTER_FILTER_ORDER). */
    public List<ActionSelectionType> getEnabledFilters() {
        return enabledFilters;
    }

    public boolean isFilterEnabled(ActionSelectionType filterType) {
        return enabledFilters.contains(filterType);
    }
}
