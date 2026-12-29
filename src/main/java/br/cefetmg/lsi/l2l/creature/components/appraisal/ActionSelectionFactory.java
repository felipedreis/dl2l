package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Seeds;
import br.cefetmg.lsi.l2l.creature.Creature;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionProbabilityFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.ActionTendencyFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.ArbiterActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.FilterBasedActionSelector;
import br.cefetmg.lsi.l2l.creature.actionSelector.MemoryFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.RandomFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.TargetDistanceFilter;
import br.cefetmg.lsi.l2l.creature.actionSelector.WorldModelFilter;
import br.cefetmg.lsi.l2l.creature.arbiter.Arbiter;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;
import br.cefetmg.lsi.l2l.creature.ml.ModelContract;
import br.cefetmg.lsi.l2l.creature.ml.WorldModelEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Builds a creature's {@link ActionSelection} from its {@link LearningSettings}: the arbiter, or the chain of
 * filters in {@link LearningSettings#MASTER_FILTER_ORDER}. Each random stream is derived from the run seed, the
 * creature's key and the stream's name, so a creature's draws do not depend on how many creatures or filters
 * exist (issue #95).
 */
public final class ActionSelectionFactory {

    private final LearningSettings settings;
    private final Creature creature;
    private final MemorySystem memorySystem;
    private final long rootSeed;
    private final long creatureKey;
    private final Logger logger;

    private ActionProbabilityFilter affordanceFilter;
    private MemoryFilter memoryFilter;
    private WorldModelFilter worldModelFilter;

    public ActionSelectionFactory(LearningSettings settings, Creature creature, MemorySystem memorySystem,
                                  long rootSeed, long creatureKey, Logger logger) {
        this.settings = settings;
        this.creature = creature;
        this.memorySystem = memorySystem;
        this.rootSeed = rootSeed;
        this.creatureKey = creatureKey;
        this.logger = logger;
    }

    /**
     * Call once. {@code engine} and {@code contract} are null when the world model is not available, and then the
     * WORLD_MODEL filter is left out; {@code wmFilterRef}, if given, receives that filter.
     */
    public ActionSelection create(WorldModelEngine engine, ModelContract contract,
                                  AtomicReference<WorldModelFilter> wmFilterRef) {
        List<ActionFilter> filters = new ArrayList<>();
        // Innate emotion→action coupling runs first as a coarse prior (soft, pass-through when empty),
        // so e.g. a hungry creature pursues EAT/APPROACH instead of SLEEP before the learned filters.
        if (settings.isActionTendencyEnabled()) {
            filters.add(new ActionTendencyFilter(settings.getActionTendencies()));
        }
        if (settings.isArbiterSelector()) {
            return arbiterSelection(filters);
        }
        for (ActionSelectionType type : LearningSettings.MASTER_FILTER_ORDER) {
            if (settings.isFilterEnabled(type)) {
                addFilter(filters, type, engine, contract, wmFilterRef);
            }
        }
        ActionSelector chain = new FilterBasedActionSelector(filters);
        return new ActionSelection(chain, null, affordanceFilter, memoryFilter, worldModelFilter);
    }

    private void addFilter(List<ActionFilter> filters, ActionSelectionType type, WorldModelEngine engine,
                           ModelContract contract, AtomicReference<WorldModelFilter> wmFilterRef) {
        switch (type) {
            case TARGET_DISTANCE -> filters.add(new TargetDistanceFilter());
            case AFFORDANCE -> {
                affordanceFilter = new ActionProbabilityFilter(creature.operantConditioning(), random("affordanceFilter"));
                filters.add(affordanceFilter);
            }
            case MEMORY -> {
                memoryFilter = new MemoryFilter(memorySystem, random("memoryFilter"));
                filters.add(memoryFilter);
            }
            case WORLD_MODEL -> {
                if (engine != null) {
                    worldModelFilter = new WorldModelFilter(engine, contract);
                    filters.add(worldModelFilter);
                    if (wmFilterRef != null) wmFilterRef.set(worldModelFilter);
                }
            }
            case RANDOM -> filters.add(new RandomFilter(random("randomFilter")));
            default -> logger.warning("FullAppraisal: unknown filter type " + type + ", skipping");
        }
    }

    /**
     * Issue #104: the arbiter replaces the legacy filters (validated away in LearningSettings) and keeps the
     * pre-filters that still apply. Its random stream exists only in this mode.
     */
    private ActionSelection arbiterSelection(List<ActionFilter> filters) {
        if (settings.isFilterEnabled(ActionSelectionType.TARGET_DISTANCE)) {
            filters.add(new TargetDistanceFilter());
        }
        ArbiterActionSelector arbiter = new ArbiterActionSelector(filters, new Arbiter(
                controllers(),
                arbiterParams(),
                random("arbiter"),
                settings.isArbiterFixedOrder() ? Arbiter.Mode.FIXED_ORDER : Arbiter.Mode.ARBITRATION,
                settings.getArbiterStopRule() == LearningSettings.ArbiterStopRule.WHOLE_DRAW
                        ? Arbiter.StopRule.WHOLE_DRAW : Arbiter.StopRule.TOP_TWO));
        return new ActionSelection(arbiter, arbiter, null, null, null);
    }

    /** Controllers cheapest first. A3 adds the episodic one (#113); A5 is A3 with the positional rule (#116). */
    private List<Arbiter.Controller> controllers() {
        List<Arbiter.Controller> controllers = new ArrayList<>();
        controllers.add(new Arbiter.Controller(Arbiter.ControllerType.OPERANT, creature.operantStore()));
        if (settings.isEpisodicEstimatorEnabled()) {
            controllers.add(new Arbiter.Controller(Arbiter.ControllerType.EPISODIC, creature.episodicStore()));
        }
        return controllers;
    }

    /** The paper's arbiter parameters with the configured theta and epsilon (the defaults are the paper's). */
    private Arbiter.Params arbiterParams() {
        Arbiter.Params defaults = Arbiter.Params.defaults();
        return new Arbiter.Params(settings.getArbiterTheta(), settings.getArbiterEpsilon(), defaults.tau(),
                defaults.noveltyScale());
    }

    private Random random(String stream) {
        return new Random(Seeds.derive(rootSeed, "creature", creatureKey, stream));
    }
}
