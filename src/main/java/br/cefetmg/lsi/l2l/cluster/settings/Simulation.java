package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.Seeds;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.PositionFactory;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Created by felipe on 03/04/17.
 */
public class Simulation {

    private Long numHolders;
    private PositionFactory positionFactory;

    private List<CreatureSetting> creatureSettings;
    private List<WorldObjectSetting> worldObjectSettings;

    private Point worldBoundaries;

    private boolean reposition;

    private int repositionDelaySeconds;

    private int maxRuntimeMinutes;
    private int maxDecisionCycles;
    private InitialDrives initialDrives = InitialDrives.NONE;
    private ActiveEmotions activeEmotions = ActiveEmotions.ALL;

    private DisabledActions disabledActions = DisabledActions.NONE;

    private LearningSettings learningSettings;

    private long seed;

    private boolean seedGenerated;

    public Simulation(){}

    public Simulation(Config config) {
        Config fullConfig = config.withFallback(ConfigFactory.load("simulation"));

        Config worldSize = fullConfig.getConfig("simulation.worldSize");

        worldBoundaries = new Point(worldSize.getDouble("width"), worldSize.getDouble("height"));

        numHolders = fullConfig.getLong("simulation.holders");

        seedGenerated = !fullConfig.hasPath("simulation.seed");
        seed = seedGenerated ? Seeds.fresh() : fullConfig.getLong("simulation.seed");

        try {
            Class<?> factoryClass = getClass().getClassLoader()
                    .loadClass(fullConfig.getString("simulation.positionFactory"));
            positionFactory = (PositionFactory) factoryClass.getConstructor(Point.class, long.class)
                    .newInstance(worldBoundaries, Seeds.derive(seed, "world"));

        } catch (Exception ex) {
            throw new IllegalArgumentException("Could\'t load the PositionFactory");
        }

        creatureSettings = new ArrayList<>();

        for(Config creatureConfig : fullConfig.getConfigList("simulation.creatureSettings")) {
            CreatureSetting creatureSetting = new CreatureSetting();
            creatureSetting.setQuantity(creatureConfig.getInt("quantity"));
            creatureSettings.add(creatureSetting);
        }

        worldObjectSettings = new ArrayList<>();

        for(Config worldObjectConfig : fullConfig.getConfigList("simulation.worldObjectSettings")) {
            WorldObjectSetting worldObjectSetting = new WorldObjectSetting();
            worldObjectSetting.setQuantity(worldObjectConfig.getInt("quantity"));
            worldObjectSetting.setType(parseWorldObjectType(worldObjectConfig.getString("objectType")));
            worldObjectSettings.add(worldObjectSetting);
        }

        reposition = fullConfig.getBoolean("simulation.reposition");

        repositionDelaySeconds = fullConfig.hasPath("simulation.repositionDelaySeconds")
                ? fullConfig.getInt("simulation.repositionDelaySeconds") : 0;

        maxRuntimeMinutes = fullConfig.hasPath("simulation.maxRuntimeMinutes")
                ? fullConfig.getInt("simulation.maxRuntimeMinutes") : 0;

        // A creature's life ends after this many decision cycles (0 = no cap, the default): every arm of an experiment gets
        // the same number of decisions whatever its speed (docs/experiments/a6_planner_single_recipe.md).
        maxDecisionCycles = fullConfig.hasPath("simulation.maxDecisionCycles")
                ? fullConfig.getInt("simulation.maxDecisionCycles") : 0;
        if (maxDecisionCycles < 0) {
            throw new IllegalArgumentException("simulation.maxDecisionCycles must not be negative: " + maxDecisionCycles);
        }

        if (fullConfig.hasPath("simulation.initialDrives")) {
            initialDrives = InitialDrives.from(fullConfig.getConfig("simulation.initialDrives"));
        }

        if (fullConfig.hasPath("simulation.activeEmotions")) {
            activeEmotions = ActiveEmotions.of(fullConfig.getStringList("simulation.activeEmotions"));
        }

        if (fullConfig.hasPath("simulation.disabledActions")) {
            disabledActions = DisabledActions.of(fullConfig.getStringList("simulation.disabledActions"));
        }

        learningSettings = parseLearningSettings(fullConfig);
    }

    private static LearningSettings parseLearningSettings(Config fullConfig) {
        if (!fullConfig.hasPath("simulation.learningSettings")) {
            return new LearningSettings();
        }
        Config ls = fullConfig.getConfig("simulation.learningSettings");

        boolean circadianEnabled    = !ls.hasPath("circadianEnabled")    || ls.getBoolean("circadianEnabled");
        boolean consolidationEnabled = !ls.hasPath("consolidationEnabled") || ls.getBoolean("consolidationEnabled");

        List<ActionSelectionType> enabledFilters;
        if (ls.hasPath("enabledFilters")) {
            List<String> names = ls.getStringList("enabledFilters");
            enabledFilters = new ArrayList<>();
            for (String name : names) {
                enabledFilters.add(ActionSelectionType.valueOf(name));
            }
        } else {
            enabledFilters = LearningSettings.MASTER_FILTER_ORDER;
        }

        // Issue #57 — neuromodulatory expectancy loop (default-off).
        boolean expectancyEnabled = ls.hasPath("expectancyEnabled") && ls.getBoolean("expectancyEnabled");
        boolean neuromodulationEnabled = ls.hasPath("neuromodulationEnabled") && ls.getBoolean("neuromodulationEnabled");

        ExpectancyMode expectancyMode = ExpectancyMode.DISCRETE;
        if (ls.hasPath("expectancyMode")) {
            expectancyMode = ExpectancyMode.valueOf(ls.getString("expectancyMode").toUpperCase());
        }

        boolean actionTendencyEnabled = ls.hasPath("actionTendencyEnabled") && ls.getBoolean("actionTendencyEnabled");
        boolean orexinEnabled         = ls.hasPath("orexinEnabled")         && ls.getBoolean("orexinEnabled");
        boolean endocrineEnabled      = ls.hasPath("endocrineEnabled")      && ls.getBoolean("endocrineEnabled");

        // Issue #85 — default-ON (note the inverted shape vs the flags above): only an
        // explicit `tickGatedCognition = false` restores the pre-#85 per-delivery cycle,
        // which exists for the p85 baseline arm and nothing else.
        boolean tickGatedCognition = !ls.hasPath("tickGatedCognition") || ls.getBoolean("tickGatedCognition");

        // Issue #99 — focal drive replaces the per-cycle most-aroused emotion (default-off).
        boolean focalDriveEnabled = ls.hasPath("focalDriveEnabled") && ls.getBoolean("focalDriveEnabled");

        // Issue #110 — operant estimator fed by closed episodes (default-off). Requires the focal
        // drive; the LearningSettings constructor rejects the combination otherwise.
        boolean operantEstimatorEnabled = ls.hasPath("operantEstimatorEnabled") && ls.getBoolean("operantEstimatorEnabled");

        // Issue #104 — which mechanism chooses the action: FILTER_BASED (default) or ARBITER.
        LearningSettings.ActionSelectorMode actionSelector = LearningSettings.ActionSelectorMode.FILTER_BASED;
        if (ls.hasPath("actionSelector")) {
            actionSelector = LearningSettings.ActionSelectorMode.valueOf(ls.getString("actionSelector").toUpperCase(java.util.Locale.ROOT));
        }

        // Focus tracker thresholds (docs/plans/focus-tracker-theta-config.md); absent = FocusTracker defaults.
        double focusThetaOn  = ls.hasPath("focusThetaOn")  ? ls.getDouble("focusThetaOn")
                : FocusTracker.Params.defaults().thetaOn();
        double focusThetaOff = ls.hasPath("focusThetaOff") ? ls.getDouble("focusThetaOff")
                : FocusTracker.Params.defaults().thetaOff();

        return new LearningSettings(circadianEnabled, consolidationEnabled, enabledFilters,
                expectancyEnabled, expectancyMode, neuromodulationEnabled, actionTendencyEnabled,
                orexinEnabled, endocrineEnabled, tickGatedCognition, focalDriveEnabled,
                operantEstimatorEnabled, actionSelector, focusThetaOn, focusThetaOff,
                !ls.hasPath("operantLearningEnabled") || ls.getBoolean("operantLearningEnabled"),
                ls.hasPath("actionTendencySet")
                        ? LearningSettings.ActionTendencySet.valueOf(ls.getString("actionTendencySet").toUpperCase(java.util.Locale.ROOT))
                        : LearningSettings.ActionTendencySet.CAMPOS,
                // A3 / A5 (issues #111-#116): the episodic controller, its fixed-order control, the key's lambda.
                ls.hasPath("episodicEstimatorEnabled") && ls.getBoolean("episodicEstimatorEnabled"),
                ls.hasPath("arbiterFixedOrder") && ls.getBoolean("arbiterFixedOrder"),
                ls.hasPath("episodicKeyLambda") ? ls.getDouble("episodicKeyLambda") : EngramKeyEncoder.DEFAULT_LAMBDA,
                // Sleep hysteresis gate: default ON; false is an experimental control (docs/plans/sleep-hysteresis-switch.md).
                !ls.hasPath("sleepHysteresisEnabled") || ls.getBoolean("sleepHysteresisEnabled"),
                // Kalman operant cell, whole-draw stop rule, APPROACH credit, theta (docs/plans/operant-kalman-and-stop-rule.md): defaults = today.
                ls.hasPath("operantEstimator")
                        ? LearningSettings.OperantKind.valueOf(ls.getString("operantEstimator").toUpperCase(java.util.Locale.ROOT))
                        : LearningSettings.OperantKind.WELFORD,
                ls.hasPath("arbiterStopRule")
                        ? LearningSettings.ArbiterStopRule.valueOf(ls.getString("arbiterStopRule").toUpperCase(java.util.Locale.ROOT))
                        : LearningSettings.ArbiterStopRule.TOP_TWO,
                !ls.hasPath("timeoutZeroesApproach") || ls.getBoolean("timeoutZeroesApproach"),
                ls.hasPath("arbiterTheta") ? ls.getDouble("arbiterTheta") : LearningSettings.DEFAULT_ARBITER_THETA,
                // Plan A.3: per-cycle transition rows (decision_steps, decision_percepts, cycle_outcomes). Default off.
                ls.hasPath("transitionLoggingEnabled") && ls.getBoolean("transitionLoggingEnabled"),
                // Exploration floor of the arbiter; default = the paper's 0.03. The JEPA collection run raises it.
                ls.hasPath("arbiterEpsilon") ? ls.getDouble("arbiterEpsilon") : LearningSettings.DEFAULT_ARBITER_EPSILON,
                // Approach commitment (docs/experiments/a6_approach_recipe.md): off by default.
                ls.hasPath("approachCommitment") ? ls.getDouble("approachCommitment") : LearningSettings.DEFAULT_APPROACH_COMMITMENT,
                ls.hasPath("approachCommitmentMaxCycles") ? ls.getInt("approachCommitmentMaxCycles") : LearningSettings.DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES,
                // Scene models in shadow mode (docs/plans/a6-scene-model-in-creature.md): empty = off.
                ls.hasPath("sceneShadowModels") ? ls.getString("sceneShadowModels") : "",
                // The scene-model planner (docs/plans/a6-planner-in-creature.md): absent plannerModel = the arbiter chooses.
                ls.hasPath("plannerModel") && !ls.getString("plannerModel").isBlank()
                        ? new PlannerSettings(ls.getString("plannerModel"),
                                ls.hasPath("plannerDepth") ? ls.getInt("plannerDepth") : PlannerSettings.DEFAULT_DEPTH,
                                ls.hasPath("plannerBeam") ? ls.getInt("plannerBeam") : PlannerSettings.DEFAULT_BEAM,
                                ls.hasPath("plannerDiscount") ? ls.getDouble("plannerDiscount") : PlannerSettings.DEFAULT_DISCOUNT,
                                ls.hasPath("plannerCorrelation") ? ls.getDouble("plannerCorrelation") : PlannerSettings.DEFAULT_CORRELATION)
                        : null,
                // Pain on the creature's clock (docs/plans/pain-recovery-on-the-clock.md): every default is the old behaviour.
                new PainSettings(ls.hasPath("painRecoveryOnClock") && ls.getBoolean("painRecoveryOnClock"),
                        ls.hasPath("painRecoveryRate") ? ls.getDouble("painRecoveryRate") : PainSettings.DEFAULTS.recoveryRate(),
                        ls.hasPath("contactPainOncePerTouch") && ls.getBoolean("contactPainOncePerTouch")));
    }

    public Long getNumHolders() {
        return numHolders;
    }

    public void setNumHolders(Long numHolders) {
        this.numHolders = numHolders;
    }

    /** Root seed of every random stream in the run; see {@link Seeds}. */
    public long getSeed() {
        return seed;
    }

    /** True when the config gave no seed and one was generated (it is logged either way). */
    public boolean isSeedGenerated() {
        return seedGenerated;
    }

    public PositionFactory getPositionFactory() {
        return positionFactory;
    }

    public void setPositionFactory(PositionFactory positionFactory) {
        this.positionFactory = positionFactory;
    }

    public List<CreatureSetting> getCreatureSettings() {
        return creatureSettings;
    }

    public void setCreatureSettings(List<CreatureSetting> creatureSettings) {
        this.creatureSettings = creatureSettings;
    }

    public List<WorldObjectSetting> getWorldObjectSettings() {
        return worldObjectSettings;
    }

    public void setWorldObjectSettings(List<WorldObjectSetting> worldObjectSettings) {
        this.worldObjectSettings = worldObjectSettings;
    }

    public Point getWorldBoundaries() {
        return worldBoundaries;
    }

    public boolean isReposition() {
        return reposition;
    }

    public int getRepositionDelaySeconds() {
        return repositionDelaySeconds;
    }

    public int getMaxRuntimeMinutes() {
        return maxRuntimeMinutes;
    }

    /** Decision cycles after which a creature's life ends; 0 = no cap. */
    public int getMaxDecisionCycles() {
        return maxDecisionCycles;
    }

    /** The actions not offered to the creatures; {@link DisabledActions#NONE} unless configured. */
    public DisabledActions getDisabledActions() {
        return disabledActions;
    }

    /** The emotions that can change; {@link ActiveEmotions#ALL} unless configured. */
    public ActiveEmotions getActiveEmotions() {
        return activeEmotions;
    }

    /** The levels the creatures' drives may start at; {@link InitialDrives#NONE} unless configured. */
    public InitialDrives getInitialDrives() {
        return initialDrives;
    }

    public LearningSettings getLearningSettings() {
        return learningSettings;
    }

    private static WorldObjectType parseWorldObjectType(String name) {
        try {
            return FruitType.valueOf(name);
        } catch (IllegalArgumentException ignored) {}
        try {
            return PlantType.valueOf(name);
        } catch (IllegalArgumentException ignored) {}
        throw new IllegalArgumentException("Unknown world object type: " + name);
    }
}
