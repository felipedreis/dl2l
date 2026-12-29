package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.bd.PlannerValueState;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.planner.CandidateValue;
import br.cefetmg.lsi.l2l.creature.planner.PlannerDecision;
import br.cefetmg.lsi.l2l.creature.planner.ScenePlan;
import br.cefetmg.lsi.l2l.creature.planner.ScenePlanner;

import java.util.List;

/**
 * The scene-model planner inside an appraisal (docs/plans/a6-planner-in-creature.md): the act it takes replaces the
 * selector's pick, and the cycle's plan rows and history record follow once the executed action is known.
 */
public final class PlannerArm implements AutoCloseable {

    private final ScenePlanner planner;
    private final MemorySystem memorySystem;
    /** The decision of the current cycle; null when nothing was planned. */
    private PlannerDecision pending;

    public PlannerArm(ScenePlanner planner, MemorySystem memorySystem) {
        this.planner = planner;
        this.memorySystem = memorySystem;
    }

    /** The planner's act among the candidates; the selector's pick stands when nothing could be planned. */
    public Action replace(Action picked, List<Perception> perceptions, double[] levels, List<Action> candidates) {
        pending = null;
        if (levels == null) {
            return picked;
        }
        PlannerDecision decision = planner.decide(memorySystem.currentDecisionCycle(), perceptions, levels, candidates);
        if (decision == null) {
            return picked;
        }
        pending = decision;
        for (Action candidate : candidates) {
            if (candidate.type == decision.action() && candidate.perception == perceptions.get(decision.rank())) {
                return candidate;
            }
        }
        return picked;
    }

    /** Adds the plan rows of this cycle's decision, if there was one, and tells the planner what was executed. */
    public void record(List<PersistenceState> batch, long creatureKey, long cycle, Action executed, double[] levels) {
        if (pending == null) {
            return;
        }
        ScenePlan plan = pending.plan();
        String reason = pending.reason().code();
        if (plan != null) {
            for (CandidateValue value : plan.values()) {
                batch.add(new PlannerValueState(creatureKey, cycle, value.action().name(), value.rank(), value.value(),
                        value == plan.best(), plan.millis(), false, reason, pending.correlation(), pending.planError(),
                        pending.stillError()));
            }
        } else {
            batch.add(new PlannerValueState(creatureKey, cycle, pending.action().name(), pending.rank(),
                    Double.NaN, true, 0.0, true, reason, pending.correlation(), pending.planError(), pending.stillError()));
        }
        planner.record(cycle, executed.type, executed.perception.id, levels);
        pending = null;
    }

    @Override
    public void close() {
        planner.close();
    }
}
