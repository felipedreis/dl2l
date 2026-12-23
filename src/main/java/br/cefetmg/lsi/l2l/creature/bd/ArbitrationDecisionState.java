package br.cefetmg.lsi.l2l.creature.bd;

import br.cefetmg.lsi.l2l.creature.arbiter.Arbiter;
import br.cefetmg.lsi.l2l.creature.arbiter.ArbitrationDecision;
import br.cefetmg.lsi.l2l.creature.arbiter.Estimate;
import br.cefetmg.lsi.l2l.creature.arbiter.ExecutedEstimate;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.Perception;

import java.util.Arrays;
import java.util.UUID;

/**
 * Issue #105: one arbiter decision, flattened for the {@code arbitration_decision_state} table (uncertainty
 * arbitration paper, App. A step 9). Written by {@code FullAppraisal} in the same batch as the cycle's
 * {@link ChosenActionState}; rows are immutable once written.
 *
 * <p>Every number comes from the decision already in hand (no extra estimate call), so the row costs nothing
 * the arbiter did not already compute. The pick is the pre-gate choice; {@code executed*} is what the creature
 * did after the hysteresis gate, with the estimates the calibration needs. Each controller's columns are
 * {@code NaN} when that controller was not consulted (or, for {@code *_q}, did not see the executed action),
 * and the table maps {@code NaN} to null: an absent value is never a number.
 *
 * <p>Built by {@link #of}, so the mapping is tested once without an actor. The per-controller values are kept
 * in arrays indexed by {@link Arbiter.ControllerType#ordinal()}, so the schema needs only the enum.
 */
public class ArbitrationDecisionState implements PersistenceState {

    private final UUID id = UUID.randomUUID();

    private long creatureKey;
    private long seq;
    private long timeMs;
    private long cycle;
    private String focalDrive;
    private double efficiency;
    private String affordableController;
    private int candidateCount;
    private String decidingController;
    private int nConsulted;
    private String source;
    private int nTiedAtMax;
    /** The novelty bonus of the chosen candidate (#114); 0 when the deciding controller has no neighbour count. */
    private double noveltyBonus;

    private String chosenAction;
    private String chosenObjectType;
    private double chosenQ;
    private double chosenSe;
    private double chosenSigma;
    private double bestQ;
    private double bestSe;
    private double bestSigma;
    /** {@code NaN} when there is one candidate. */
    private double runnerUpQ = Double.NaN;
    private double runnerUpSe = Double.NaN;
    private double runnerUpSigma = Double.NaN;

    private String executedAction;
    private String executedObjectType;
    private String executedSource;
    private double executedQ;
    private double executedSe;
    private double executedSigma;

    /** Plan A.3: the drive levels at decision time in {@code FocusTracker.DRIVES} order; NaN when not supplied. */
    private final double[] driveLevels = nans(4);
    /** Plan A.3: the executed action's target key; null when the action has no perception id. */
    private Long executedTargetKey;

    private final double[] conf = unset();
    private final double[] controllerQ = unset();
    private final double[] controllerSe = unset();
    private final double[] controllerSigma = unset();
    /** Per controller, the {@link Estimate.Basis} of the estimate of the executed candidate; null when the controller was not consulted. */
    private final String[] controllerBasis = new String[Arbiter.ControllerType.values().length];

    public ArbitrationDecisionState() { }

    /**
     * @param creatureKey creature key, as every per-creature table
     * @param seq          per-creature decision counter, from 0
     * @param timeMs       wall clock at persist
     * @param cycle        the decision cycle ({@code DecisionRecord.cycle}), the join key of {@code episode_return}
     * @param focalDrive   the focal drive of the decision, {@code null} when no episode is open
     * @param efficiency   the behavioural efficiency the arbiter was given
     * @param decision     the decision
     * @param executed     the executed action's estimates, after the gate; not null
     */
    public static ArbitrationDecisionState of(long creatureKey, long seq, long timeMs, long cycle, String focalDrive,
                                              double efficiency, ArbitrationDecision decision, ExecutedEstimate executed) {
        return of(creatureKey, seq, timeMs, cycle, focalDrive, efficiency, decision, executed, null);
    }

    /**
     * As {@link #of(long, long, long, long, String, double, ArbitrationDecision, ExecutedEstimate)}, plus the drive
     * levels at decision time ({@code h}, four entries in {@code FocusTracker.DRIVES} order, or null for none).
     */
    public static ArbitrationDecisionState of(long creatureKey, long seq, long timeMs, long cycle, String focalDrive,
                                              double efficiency, ArbitrationDecision decision, ExecutedEstimate executed,
                                              double[] driveLevels) {
        if (decision == null || executed == null) {
            throw new IllegalArgumentException("decision and executed estimate must not be null");
        }
        if (driveLevels != null && driveLevels.length != 4) {
            throw new IllegalArgumentException("h must have four drive levels");
        }
        ArbitrationDecisionState state = new ArbitrationDecisionState();
        state.creatureKey = creatureKey;
        state.seq = seq;
        state.timeMs = timeMs;
        state.cycle = cycle;
        state.focalDrive = focalDrive;
        state.efficiency = efficiency;
        state.affordableController = decision.mostExpensiveAffordable().name();
        state.candidateCount = decision.candidateCount();
        state.decidingController = decision.decidingController().name();
        state.nConsulted = decision.consultations().size();
        state.source = decision.source().name();
        state.nTiedAtMax = decision.nTiedAtMax();
        state.noveltyBonus = decision.noveltyBonus();

        state.chosenAction = decision.chosen().type.name();
        state.chosenObjectType = objectTypeName(decision.chosen());
        state.chosenQ = decision.chosenEstimate().qValue();
        state.chosenSe = decision.chosenEstimate().se();
        state.chosenSigma = decision.chosenEstimate().sigma();
        state.bestQ = decision.bestEstimate().qValue();
        state.bestSe = decision.bestEstimate().se();
        state.bestSigma = decision.bestEstimate().sigma();
        if (decision.runnerUpEstimate() != null) {
            state.runnerUpQ = decision.runnerUpEstimate().qValue();
            state.runnerUpSe = decision.runnerUpEstimate().se();
            state.runnerUpSigma = decision.runnerUpEstimate().sigma();
        }

        state.executedAction = executed.action().type.name();
        state.executedObjectType = objectTypeName(executed.action());
        state.executedSource = executed.source().name();
        state.executedQ = executed.deciding().qValue();
        state.executedSe = executed.deciding().se();
        state.executedSigma = executed.deciding().sigma();
        Perception executedPerception = executed.action().perception;
        state.executedTargetKey = executedPerception != null && executedPerception.id != null
                ? executedPerception.id.key : null;
        if (driveLevels != null) {
            System.arraycopy(driveLevels, 0, state.driveLevels, 0, driveLevels.length);
        }

        for (ArbitrationDecision.Consultation c : decision.consultations()) {
            state.conf[c.controller().ordinal()] = c.conf();
        }
        executed.byController().forEach((type, estimate) -> {
            state.controllerQ[type.ordinal()] = estimate.qValue();
            state.controllerSe[type.ordinal()] = estimate.se();
            state.controllerSigma[type.ordinal()] = estimate.sigma();
            state.controllerBasis[type.ordinal()] = estimate.basis().name();
        });
        return state;
    }

    private static double[] unset() {
        return nans(Arbiter.ControllerType.values().length);
    }

    private static double[] nans(int count) {
        double[] values = new double[count];
        Arrays.fill(values, Double.NaN);
        return values;
    }

    /** The object type of an action, by the same rule as {@code Valuation}'s episode rows: null when absent. */
    private static String objectTypeName(Action action) {
        return action.getTarget() != null ? action.getTarget().name() : null;
    }

    public UUID getId() { return id; }
    public long getCreatureKey() { return creatureKey; }
    public long getSeq() { return seq; }
    public long getTimeMs() { return timeMs; }
    public long getCycle() { return cycle; }
    public String getFocalDrive() { return focalDrive; }
    public double getEfficiency() { return efficiency; }
    public String getAffordableController() { return affordableController; }
    public int getCandidateCount() { return candidateCount; }
    public String getDecidingController() { return decidingController; }
    public int getNConsulted() { return nConsulted; }
    public String getSource() { return source; }
    public int getNTiedAtMax() { return nTiedAtMax; }
    public double getNoveltyBonus() { return noveltyBonus; }
    public String getChosenAction() { return chosenAction; }
    public String getChosenObjectType() { return chosenObjectType; }
    public double getChosenQ() { return chosenQ; }
    public double getChosenSe() { return chosenSe; }
    public double getChosenSigma() { return chosenSigma; }
    public double getBestQ() { return bestQ; }
    public double getBestSe() { return bestSe; }
    public double getBestSigma() { return bestSigma; }
    public double getRunnerUpQ() { return runnerUpQ; }
    public double getRunnerUpSe() { return runnerUpSe; }
    public double getRunnerUpSigma() { return runnerUpSigma; }
    public String getExecutedAction() { return executedAction; }
    public String getExecutedObjectType() { return executedObjectType; }
    public String getExecutedSource() { return executedSource; }
    public double getExecutedQ() { return executedQ; }
    public double getExecutedSe() { return executedSe; }
    public double getExecutedSigma() { return executedSigma; }
    public Long getExecutedTargetKey() { return executedTargetKey; }
    public double getH(int drive) { return driveLevels[drive]; }

    public double getConf(Arbiter.ControllerType controller) { return conf[controller.ordinal()]; }
    public double getControllerQ(Arbiter.ControllerType controller) { return controllerQ[controller.ordinal()]; }
    public double getControllerSe(Arbiter.ControllerType controller) { return controllerSe[controller.ordinal()]; }
    public double getControllerSigma(Arbiter.ControllerType controller) { return controllerSigma[controller.ordinal()]; }
    public String getControllerBasis(Arbiter.ControllerType controller) { return controllerBasis[controller.ordinal()]; }
}
