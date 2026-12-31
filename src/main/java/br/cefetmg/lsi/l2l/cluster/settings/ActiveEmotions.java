package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.common.Constants;

import java.util.List;
import java.util.Set;

/**
 * The emotions that can change in a run ({@code simulation.activeEmotions}). Only hunger, sleep, pain and tedium can be
 * listed, and hunger and sleep must be (they are lethal). One of the four that is not listed stays at
 * {@link Constants#MIN_AROUSAL_LEVEL}. Without the setting all four are active.
 *
 * <p>Immutable, so it is safe to share between actors.
 */
public final class ActiveEmotions {

    /** The emotions that can be configured. */
    public static final List<String> CONFIGURABLE =
            List.of(Constants.HUNGER, Constants.SLEEP, Constants.PAIN, Constants.TEDIUM);

    private static final List<String> REQUIRED = List.of(Constants.HUNGER, Constants.SLEEP);

    public static final ActiveEmotions ALL = new ActiveEmotions(Set.copyOf(CONFIGURABLE));

    private final Set<String> names;

    private ActiveEmotions(Set<String> names) {
        this.names = names;
    }

    /**
     * @throws IllegalArgumentException on a name outside {@link #CONFIGURABLE}, or without hunger or sleep
     */
    public static ActiveEmotions of(List<String> names) {
        for (String name : names) {
            if (!CONFIGURABLE.contains(name)) {
                throw new IllegalArgumentException("simulation.activeEmotions: " + name + " is not one of " + CONFIGURABLE);
            }
        }
        if (!names.containsAll(REQUIRED)) {
            throw new IllegalArgumentException("simulation.activeEmotions must include " + REQUIRED + ", got " + names);
        }
        return new ActiveEmotions(Set.copyOf(names));
    }

    public boolean contains(String name) {
        return names.contains(name);
    }
}
