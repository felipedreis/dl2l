package br.cefetmg.lsi.l2l.creature.memory;

import br.cefetmg.lsi.l2l.creature.ComponentRef;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.arbiter.ClosedEpisodes;
import br.cefetmg.lsi.l2l.creature.arbiter.ClosedStep;
import br.cefetmg.lsi.l2l.creature.arbiter.DecisionRecord;
import br.cefetmg.lsi.l2l.creature.arbiter.EpisodeBuffer;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusEvent;
import br.cefetmg.lsi.l2l.creature.arbiter.HomeostaticValue;
import br.cefetmg.lsi.l2l.creature.bd.CycleOutcomeState;
import br.cefetmg.lsi.l2l.creature.bd.PersistenceState;
import br.cefetmg.lsi.l2l.metrics.MetricsExtension;

import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public class MemorySystemActor implements MemorySystem {

    private static final int MAX_SIZE = 1000;
    private static final int MAX_ENGRAM_SIZE = 1000;
    private static final double LAMBDA = Math.log(2) / Constants.TRACE_DECAY_HALF_LIFE;

    private final ArrayDeque<ShortTermMemory> all = new ArrayDeque<>();
    private final HashMap<SequentialId, List<ShortTermMemory>> byId = new HashMap<>();
    private final BoundedEngramStore engrams = new BoundedEngramStore(Constants.MAX_ENGRAMS_PER_KEY);
    /**
     * Consummatory engrams get their own FIFO so the flood of approach traces cannot evict them.
     * Same cap, but it now buys ~1000 feeding memories instead of ~8 — enough to cover a
     * creature's entire feeding history rather than its last three seconds of it.
     */
    private final BoundedEngramStore consummatoryEngrams =
            new BoundedEngramStore(Constants.MAX_ENGRAMS_PER_KEY);

    private final SequentialId creatureId;
    private final MetricsExtension.Impl metricsExt;

    private long decisionCycle = 0;

    private static final Logger LOGGER = Logger.getLogger(MemorySystemActor.class.getName());

    /** Set by {@link #enableEpisodes}; true is the paper's original timeout rule. */
    private boolean timeoutZeroesApproach = true;

    /** Issue #110: null until {@link #enableEpisodes}. Single writer: this actor. */
    private EpisodeBuffer episodes;
    private ComponentRef valuation;
    /** Steps the buffer wrote during the current call, sent to Valuation (or returned on death) at its end. */
    private final List<ClosedStep> written = new ArrayList<>();

    public MemorySystemActor() {
        this(null, null);
    }

    public MemorySystemActor(SequentialId creatureId, MetricsExtension.Impl metricsExt) {
        this(creatureId, metricsExt, null);
    }

    /**
     * @param transitionSink where {@code cycle_outcomes} rows go (BDActor), or null when transition logging is off.
     *                       Written by this actor with a fire-and-forget {@code tell}, so the hot path never blocks.
     */
    public MemorySystemActor(SequentialId creatureId, MetricsExtension.Impl metricsExt, ComponentRef transitionSink) {
        this.creatureId = creatureId;
        this.metricsExt = metricsExt;
        this.transitionSink = transitionSink;
    }

    /** Plan A.3: null unless transition logging is on; then every attributed outcome is also written as a row. */
    private final ComponentRef transitionSink;

    @Override
    public void addShortTermMemory(ShortTermMemory stm) {
        all.addLast(stm);
        byId.computeIfAbsent(stm.id(), stmId -> new ArrayList<>()).add(stm);

        if (all.size() > MAX_SIZE) {
            ShortTermMemory evicted = all.pollFirst();
            List<ShortTermMemory> bucket = byId.get(evicted.id());
            if (bucket != null) {
                bucket.remove(evicted);
                if (bucket.isEmpty()) byId.remove(evicted.id());
            }
        }

        if (metricsExt != null) {
            metricsExt.setGauge("dl2l_creature_memory_count", creatureId.toString(), all.size());
        }
    }

    @Override
    public List<ShortTermMemory> getMemories(SequentialId id) {
        List<ShortTermMemory> bucket = byId.get(id);
        return bucket != null ? new ArrayList<>(bucket) : new ArrayList<>();
    }

    @Override
    public void tickDecisionCycle() {
        decisionCycle++;
    }

    @Override
    public long currentDecisionCycle() {
        return decisionCycle;
    }

    @Override
    public List<Engram> reinforceWarmTraces(double emotionDelta, long currentCycle) {
        List<Engram> produced = new ArrayList<>();
        for (ShortTermMemory trace : all) {
            long gap = currentCycle - trace.cognitiveCycle();
            if (gap < 0) continue;
            double eligibility = Math.exp(-LAMBDA * gap);
            if (eligibility < Constants.MIN_TRACE_ELIGIBILITY) continue;

            Engram engram = new Engram(
                    trace.actionType(), trace.id(), trace.emotion(),
                    trace.perception(), trace.cognitiveCycle(),
                    emotionDelta * eligibility, eligibility, currentCycle);
            addEngram(engram);
            produced.add(engram);
        }
        return produced;
    }

    @Override
    public void addEngram(Engram engram) {
        engrams.add(engram);
        // Consummatory engrams are ALSO kept here, not moved: the general store still backs
        // consolidation and anything else reading the full trace history, so routing them away
        // from it would silently change those. This store exists to stop them being evicted, not
        // to reclassify them.
        if (engram.actionType() != null && engram.actionType().isConsummatory()) {
            consummatoryEngrams.add(engram);
        }
    }

    @Override
    public List<Engram> getRecentEngrams(int windowSize) {
        return engrams.recent(windowSize);
    }

    @Override
    public List<Engram> getRecentConsummatoryEngrams(int windowSize) {
        return consummatoryEngrams.recent(windowSize);
    }

    @Override
    public void enableEpisodes(ComponentRef valuation) {
        enableEpisodes(valuation, true);
    }

    @Override
    public void enableEpisodes(ComponentRef valuation, boolean timeoutZeroesApproach) {
        this.valuation = valuation;
        this.timeoutZeroesApproach = timeoutZeroesApproach;
        this.episodes = newEpisodeBuffer();
    }

    private EpisodeBuffer newEpisodeBuffer() {
        EpisodeBuffer buffer = new EpisodeBuffer(HomeostaticValue.defaults(), EpisodeBuffer.DEFAULT_GAMMA,
                EpisodeBuffer.DEFAULT_SETTLE_CYCLES, timeoutZeroesApproach);
        buffer.addSink(written::addAll);
        return buffer;
    }

    @Override
    public void recordDecision(DecisionRecord decision) {
        episodeCall(() -> episodes.onDecision(decision.cycle(), decision.action(), decision.driveLevels(), decision.focalDrive(), decision.chosenQ()));
    }

    @Override
    public void recordFocusEvents(List<FocusEvent> events) {
        episodeCall(() -> events.forEach(episodes::onFocus));
    }

    @Override
    public void recordOutcome(double[] outcome) {
        // Plan A.3: written before the episodes guard, so it lands even when no episode buffer is enabled.
        if (transitionSink != null) {
            transitionSink.tell(new PersistenceState[] {
                    new CycleOutcomeState(creatureId.key, decisionCycle, outcome)});
        }
        episodeCall(() -> episodes.onOutcome((int) decisionCycle, outcome));
    }

    @Override
    public List<ClosedStep> closeOnDeath(int cycle, double[] lethalDeviation) {
        if (episodes == null) {
            return List.of();
        }
        written.clear();
        try {
            episodes.onDeath(cycle, lethalDeviation);
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "episode buffer: death close-out failed for " + creatureId, exception);
        }
        List<ClosedStep> out = List.copyOf(written);
        written.clear();
        return out;
    }

    /**
     * Runs one buffer call, then sends what it wrote to Valuation. The episode bookkeeping is an add-on:
     * a broken tracker invariant or a bad vector drops the buffered episodes (a fresh buffer, so no
     * half-closed state survives) and the next {@code Opened} starts clean, instead of failing the
     * memory system that the cognitive cycle depends on.
     */
    private void episodeCall(Runnable call) {
        if (episodes == null) {
            return;
        }
        written.clear();
        try {
            call.run();
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "episode buffer reset for " + creatureId, exception);
            episodes = newEpisodeBuffer();
            written.clear();
        }
        if (!written.isEmpty()) {
            valuation.tell(new ClosedEpisodes(written));
            written.clear();
        }
    }
}
