package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.creature.bd.ArbitrationDecisionState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusStateBuilder;
import br.cefetmg.lsi.l2l.creature.bd.ChosenActionState;
import br.cefetmg.lsi.l2l.creature.bd.MemoryDecisionState;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.components.CreatureComponent;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.ml.SceneShadow;
import br.cefetmg.lsi.l2l.stimuli.CorticalStimulus;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The persisted trail of the decisions: one batch per cycle (#84 atomicity) with the stimulus-response change, the
 * chosen action and, when on, the arbitration, transition, planner and shadow-model rows, in that order; then the
 * memory-decision row on its own.
 */
public final class DecisionJournal {

    private final CreatureComponent component;
    private final ActionSelection selection;
    private final MemorySystem memorySystem;
    private final CandidateActions candidateActions;
    private final boolean transitionLogging;
    private final PlannerArm planner;
    private final SceneShadow shadow;
    private final Consumer<PersistenceState[]> persistence;

    /** Orders {@link ArbitrationDecisionState} rows within a creature. */
    private long arbitrationDecisionSeq = 0;
    /** Orders {@link MemoryDecisionState} rows within a creature. */
    private long memoryDecisionSeq = 0;

    /**
     * @param component the component the rows are about
     * @param planner   null when the planner is off
     * @param shadow    null when no model runs in shadow mode
     */
    public DecisionJournal(CreatureComponent component, ActionSelection selection, MemorySystem memorySystem,
                           CandidateActions candidateActions, LearningSettings settings, PlannerArm planner,
                           SceneShadow shadow, Consumer<PersistenceState[]> persistence) {
        this.component = component;
        this.selection = selection;
        this.memorySystem = memorySystem;
        this.candidateActions = candidateActions;
        this.transitionLogging = settings.isTransitionLoggingEnabled();
        this.planner = planner;
        this.shadow = shadow;
        this.persistence = persistence;
    }

    public void record(EmotionalStimulus emotional, CorticalStimulus cortical, Action executed, CycleSelection made,
                       ArbiterReport report) {
        long creatureKey = component.id().key;
        FocusReading focus = made.focus();
        long inferenceMs = selection.lastInferenceDurationMs();
        ChangeStimulusState change = new ChangeStimulusStateBuilder(component, component.id())
                .buildOneReceivedOneEmitted(emotional, cortical);
        List<PersistenceState> batch = new ArrayList<>();
        batch.add(change);
        batch.add(new ChosenActionState(change, selection.lastSelectionType(), executed.type, executed.perception.id,
                inferenceMs, focus.focalDrive()));
        if (made.arbitration() != null && report.executed() != null) {
            batch.add(ArbitrationDecisionState.of(creatureKey, arbitrationDecisionSeq++,
                    System.currentTimeMillis(), report.cycle(), focus.focalDrive(), made.context().efficiency(),
                    made.arbitration(), report.executed(), focus.levels()));
        }
        // Plan A.3: the transition rows join this batch, so their cycle is this cycle's decision cycle.
        if (transitionLogging) {
            TransitionRows.append(batch, creatureKey, report.cycle(), emotional.getPerceptions(), executed, focus);
        }
        if (planner != null) {
            planner.record(batch, creatureKey, report.cycle(), executed, focus.levels());
        }
        if (shadow != null && focus.levels() != null) {
            batch.addAll(shadow.predict(report.cycle(), emotional.getPerceptions(), focus.levels(),
                    candidateActions::offeredTypes));
            shadow.record(report.cycle(), executed.type, focus.levels());
        }
        persistence.accept(batch.toArray(new PersistenceState[0]));
        recordMemoryDecision(creatureKey);
    }

    /**
     * Logs what the episodic-memory filter had to go on this cycle, if it was consulted at all. Taking the decision
     * clears it, so a cycle where an earlier filter decided on its own (and memory therefore never ran) writes nothing
     * rather than re-logging a stale one.
     */
    private void recordMemoryDecision(long creatureKey) {
        selection.takeMemoryDecision().ifPresent(decision -> persistence.accept(new PersistenceState[] {
                new MemoryDecisionState(creatureKey, memoryDecisionSeq++, System.currentTimeMillis(),
                        memorySystem.currentDecisionCycle(),
                        decision.engramWindow(), decision.candidates(), decision.objects(), decision.scored(),
                        decision.returned(), decision.winningScore(), decision.runnerUpScore(), decision.decided(),
                        decision.objectType(), decision.target())}));
    }
}
