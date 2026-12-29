package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.actionSelector.ActionProbabilityFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.ArbiterActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.MemoryFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.SelectionContext;
import br.cefetmg.lsi.l2l.creature.actionSelector.WorldModelFilter;
import br.cefetmg.lsi.l2l.creature.arbiter.ArbitrationDecision;
import br.cefetmg.lsi.l2l.creature.arbiter.ExecutedEstimate;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.common.Action;

import java.util.List;
import java.util.Optional;

/**
 * The creature's action selector with the filters that need something from outside each cycle. Built by
 * {@link ActionSelectionFactory}; the selector is the strategy, and any of the other parts may be null.
 */
public final class ActionSelection {

    private final ActionSelector selector;
    /** The same object as {@code selector} when the arbiter chooses, else null. */
    private final ArbiterActionSelector arbiter;
    private final ActionProbabilityFilter affordanceFilter;
    private final MemoryFilter memoryFilter;
    private final WorldModelFilter worldModelFilter;

    ActionSelection(ActionSelector selector, ArbiterActionSelector arbiter, ActionProbabilityFilter affordanceFilter,
                    MemoryFilter memoryFilter, WorldModelFilter worldModelFilter) {
        this.selector = selector;
        this.arbiter = arbiter;
        this.affordanceFilter = affordanceFilter;
        this.memoryFilter = memoryFilter;
        this.worldModelFilter = worldModelFilter;
    }

    /** Gives the world-model filter the internal state its predictions are conditioned on, if there is one. */
    public void conditionWorldModel(InternalStateEncoder encoder) {
        if (worldModelFilter != null) {
            worldModelFilter.updateInternalState(encoder.encode());
        }
    }

    /**
     * Neuromodulation (deprecated, issue #140): dopamine raises the affordance softmax temperature and makes
     * unexplored objects more attractive to the memory filter; serotonin biases toward quiet actions.
     */
    public void modulate(TonicLevels tonics) {
        if (affordanceFilter != null) {
            affordanceFilter.setModulation(tonics.dopamine(), tonics.serotonin());
        }
        if (memoryFilter != null) {
            memoryFilter.setModulation(tonics.dopamine());
        }
    }

    public CycleSelection select(List<Action> candidates, FocusReading focus, double behaviouralEfficiency) {
        SelectionContext context = new SelectionContext(focus.regulated(), focus.levels(), focus.focalDrive(),
                behaviouralEfficiency);
        Action chosen = selector.selectOne(candidates, context);
        ArbitrationDecision arbitration = arbiter == null ? null : arbiter.takeLastDecision().orElse(null);
        return new CycleSelection(chosen, candidates, focus, context, arbitration);
    }

    /**
     * The estimates of the action that is executed, which may differ from the arbiter's pick; null outside the
     * arbiter mode.
     */
    public ExecutedEstimate executedEstimate(CycleSelection selection, Action executed) {
        return selection.arbitration() == null ? null
                : ExecutedEstimate.of(selection.arbitration(), executed,
                        candidate -> arbiter.valueOf(candidate, selection.context()));
    }

    public ActionSelectionType lastSelectionType() {
        return selector.lastSelectionType();
    }

    public long lastInferenceDurationMs() {
        return worldModelFilter != null ? worldModelFilter.getLastInferenceDurationMs() : 0L;
    }

    /** What the episodic-memory filter had to go on, if it was consulted since the last call (which clears it). */
    public Optional<MemoryFilter.Decision> takeMemoryDecision() {
        return memoryFilter == null ? Optional.empty() : memoryFilter.takeLastDecision();
    }
}
