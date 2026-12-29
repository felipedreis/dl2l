package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.arbiter.DecisionRecord;
import br.cefetmg.lsi.l2l.creature.arbiter.ExecutedEstimate;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;

import java.util.List;

/**
 * Issue #110: sends a cycle's focus-tracker events, then the decision, to the memory system, whose episode buffer sits
 * between the decisions and the valuation of their outcomes. Events go first so a decision is always processed under
 * the focus it was made with. Only when the tracker exists (focalDriveEnabled), so with the flag off nothing is sent.
 */
public final class ArbiterReporter {

    private static final ArbiterReport NOTHING_TOLD = new ArbiterReport(0, null);

    private final ActionSelection selection;
    private final MemorySystem memorySystem;
    private final boolean tracking;

    public ArbiterReporter(ActionSelection selection, MemorySystem memorySystem, boolean tracking) {
        this.selection = selection;
        this.memorySystem = memorySystem;
        this.tracking = tracking;
    }

    public ArbiterReport report(CycleSelection made, Action executed) {
        if (!tracking) {
            return NOTHING_TOLD;
        }
        // Issue #105: the executed action's estimates, resolved once and shared by the decision record and the
        // persisted arbitration decision. Null outside the arbiter mode, which requires the focus tracker
        // (LearningSettings: ARBITER requires the operant estimator, which requires focalDriveEnabled).
        ExecutedEstimate estimate = selection.executedEstimate(made, executed);
        // The decision cycle is read from the memory system, the value DecisionRecord and episode_return.step_cycle
        // carry, so the row's cycle is the join key by construction and not by two counters staying equal.
        int cycle = (int) memorySystem.currentDecisionCycle();
        FocusReading focus = made.focus();
        if (!focus.events().isEmpty()) {
            memorySystem.recordFocusEvents(List.copyOf(focus.events()));
        }
        memorySystem.recordDecision(new DecisionRecord(cycle, executed, focus.levels(), focus.focalDrive(),
                estimate != null ? estimate.deciding().qValue() : Double.NaN));
        return new ArbiterReport(cycle, estimate);
    }
}
