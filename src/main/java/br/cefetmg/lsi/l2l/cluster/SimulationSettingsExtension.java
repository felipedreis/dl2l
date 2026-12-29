package br.cefetmg.lsi.l2l.cluster;

import akka.actor.AbstractExtensionId;
import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.common.Seeds;
import akka.actor.Extension;
import akka.actor.ExtendedActorSystem;
import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.InitialDrives;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Akka Extension that makes the simulation's LearningSettings available to any actor
 * on this JVM node without passing them through every constructor.
 *
 * Global settings are initialised once from Holder.preStart():
 *   SimulationSettingsExtension.of(system).configure(simulation.getLearningSettings())
 *
 * Per-creature overrides are registered by CreatureActor.init() and released in kill():
 *   SimulationSettingsExtension.of(system).configure(id.key, perCreatureSettings)
 *   SimulationSettingsExtension.of(system).releaseCreatureSettings(id.key)
 *
 * Components read the effective settings (per-creature if set, else global) in preStart():
 *   LearningSettings s = SimulationSettingsExtension.of(context().system()).learningSettings(id.key);
 */
public class SimulationSettingsExtension extends AbstractExtensionId<SimulationSettingsExtension.Impl> {

    public static final SimulationSettingsExtension Id = new SimulationSettingsExtension();

    public static Impl of(ActorSystem system) {
        return system.registerExtension(Id);
    }

    @Override
    public Impl createExtension(ExtendedActorSystem system) {
        return new Impl();
    }

    public static class Impl implements Extension {

        private volatile LearningSettings globalSettings = new LearningSettings();

        private final ConcurrentHashMap<Long, LearningSettings> perCreatureSettings = new ConcurrentHashMap<>();

        private volatile long seed = Seeds.fresh();

        private volatile int maxDecisionCycles = 0;

        /** Root seed for this run's random streams (issue #95); set by Holder before any creature spawns. */
        public void configureSeed(long seed) {
            this.seed = seed;
        }

        public long seed() {
            return seed;
        }

        /** Set by Holder before any creature spawns: decision cycles after which a creature's life ends (0 = no cap). */
        public void configureMaxDecisionCycles(int maxDecisionCycles) {
            this.maxDecisionCycles = maxDecisionCycles;
        }

        public int maxDecisionCycles() {
            return maxDecisionCycles;
        }

        private volatile InitialDrives initialDrives = InitialDrives.NONE;

        /** Set by Holder before any creature spawns: the levels the creatures' drives may start at. */
        public void configureInitialDrives(InitialDrives initialDrives) {
            this.initialDrives = initialDrives;
        }

        public InitialDrives initialDrives() {
            return initialDrives;
        }

        private volatile ActiveEmotions activeEmotions = ActiveEmotions.ALL;

        /** Set by Holder before any creature spawns: the emotions that can change in this run. */
        public void configureActiveEmotions(ActiveEmotions activeEmotions) {
            this.activeEmotions = activeEmotions;
        }

        public ActiveEmotions activeEmotions() {
            return activeEmotions;
        }

        private volatile DisabledActions disabledActions = DisabledActions.NONE;

        /** Set by Holder before any creature spawns: the actions that are not offered in this run. */
        public void configureDisabledActions(DisabledActions disabledActions) {
            this.disabledActions = disabledActions;
        }

        public DisabledActions disabledActions() {
            return disabledActions;
        }

        /** Called once by Holder before any creature actor is created. */
        public void configure(LearningSettings settings) {
            this.globalSettings = settings;
        }

        /** Register a per-creature override; called by CreatureActor.init() before spawning components. */
        public void configure(long creatureKey, LearningSettings settings) {
            perCreatureSettings.put(creatureKey, settings);
        }

        /** Returns the global settings (used as fallback or when no creature key is relevant). */
        public LearningSettings learningSettings() {
            return globalSettings;
        }

        /** Returns per-creature settings if registered, falling back to the global default. */
        public LearningSettings learningSettings(long creatureKey) {
            return perCreatureSettings.getOrDefault(creatureKey, globalSettings);
        }

        /** Called by CreatureActor.kill() to clean up the per-creature override. */
        public void releaseCreatureSettings(long creatureKey) {
            perCreatureSettings.remove(creatureKey);
        }
    }
}
