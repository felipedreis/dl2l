package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.Creature;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.creature.bd.SleepEpisodeState;
import br.cefetmg.lsi.l2l.creature.common.Action;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.ml.SleepStarted;
import br.cefetmg.lsi.l2l.stimuli.CholinergicStimulus;

import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * A creature's sleep: the anti-micro-nap gate, the current sleep episode, the cholinergic clearing it sends and the
 * onset and wake signals.
 */
public final class SleepRegulator {

    private final SequentialId id;
    private final Supplier<SequentialId> stimulusIds;
    private final Creature creature;
    private final Consumer<PersistenceState> persistence;
    private final boolean hysteresisEnabled;
    private final Logger logger;

    private boolean asleep;
    private int dwellTicks;
    private long onsetCycle;
    private int batchTickCount;

    /**
     * @param id          the owning component's id, the origin of the stimuli
     * @param stimulusIds the owning component's stimulus id sequence
     * @param persistence where a finished episode's row goes
     */
    public SleepRegulator(SequentialId id, Supplier<SequentialId> stimulusIds, Creature creature,
                          Consumer<PersistenceState> persistence, boolean hysteresisEnabled, Logger logger) {
        this.id = id;
        this.stimulusIds = stimulusIds;
        this.creature = creature;
        this.persistence = persistence;
        this.hysteresisEnabled = hysteresisEnabled;
        this.logger = logger;
    }

    /**
     * Once asleep, the creature stays asleep for at least {@link Constants#MIN_SLEEP_TICKS} cycles. Without this
     * gate the orexin boundary (sleep pressure about 3.5, the gate threshold) is numerically unstable and the creature
     * flickers in and out of sleep every 1–2 cycles, accumulating negligible cholinergic clearing and never actually
     * resting. An overridden action becomes SLEEP on the same perception, so the motor command follows the sleep
     * posture.
     */
    public Action hold(Action action) {
        if (action.type != ActionType.SLEEP && holdsSleep(hysteresisEnabled, asleep, dwellTicks)) {
            return new Action(ActionType.SLEEP, action.perception);
        }
        return action;
    }

    /**
     * Whether the gate holds a creature in SLEEP: the switch is on, a sleep episode is active and it has not yet
     * lasted {@link Constants#MIN_SLEEP_TICKS} cycles. Pure, so the switch and the boundary are testable without a
     * creature.
     */
    static boolean holdsSleep(boolean hysteresisEnabled, boolean episodeActive, int dwellTicks) {
        return hysteresisEnabled && episodeActive && dwellTicks < Constants.MIN_SLEEP_TICKS;
    }

    /**
     * Follows the sleep episode with the action that is executed this cycle.
     *
     * <p>Clearing is batched: it goes to homeostatic regulation every {@code HOMEO_BATCH_SIZE} sleep ticks (the
     * metabolic batching rate of PartialAppraisal) to prevent queue starvation, and what is left goes on wake, so none
     * is lost. On onset a {@link SleepStarted} signal tells the memory consolidator to start training in the
     * background.
     */
    public void observe(Action executed, long cycle) {
        if (executed.type == ActionType.SLEEP) {
            sleepTick(cycle);
        } else if (asleep) {
            wake(cycle);
        }
    }

    private void sleepTick(long cycle) {
        batchTickCount++;
        if (batchTickCount >= Constants.HOMEO_BATCH_SIZE) {
            sendClearing();
            batchTickCount = 0;
        }
        if (asleep) {
            dwellTicks++;
            return;
        }
        asleep = true;
        dwellTicks = 0;
        onsetCycle = cycle;
        logger.fine(String.format("FullAppraisal[%s]: SLEEP onset at cycle %d", id, cycle));
        creature.memoryConsolidator().tell(new SleepStarted(cycle));
    }

    private void wake(long cycle) {
        if (batchTickCount > 0) {
            sendClearing();
        }
        logger.fine(String.format("FullAppraisal[%s]: WAKE after %d sleep cycles at cycle %d", id, dwellTicks, cycle));
        persistence.accept(new SleepEpisodeState(id.key, onsetCycle, cycle, dwellTicks));
        asleep = false;
        dwellTicks = 0;
        batchTickCount = 0;
    }

    private void sendClearing() {
        creature.homeostatic().tell(new CholinergicStimulus(id, stimulusIds.get(),
                batchTickCount * Constants.CHOLINERGIC_DELTA));
    }
}
