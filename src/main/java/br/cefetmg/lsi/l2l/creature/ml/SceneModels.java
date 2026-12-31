package br.cefetmg.lsi.l2l.creature.ml;

import java.util.List;

/**
 * The scene models the creature can load ({@code /models/scene/<name>/}) and how each reads a scene: v3 and v4 one slot per object
 * with the first entry kept ({@link SceneEncoding}, 11 numbers per slot), v5, v6 and v7 one slot per object with the sense flags
 * ({@link ObjectSceneEncoding}, 14 numbers per slot); v3 and v5 take one cycle of history, v4, v6 and v7 a window of
 * {@link SceneEncoding#HISTORY_WINDOW} cycles.
 */
public final class SceneModels {

    /** Every model name the creature knows. */
    public static final List<String> NAMES = List.of("v3", "v4", "v5", "v6", "v7");

    private SceneModels() { }

    public static boolean isKnown(String name) {
        return NAMES.contains(name);
    }

    /** True for the models that read a window of history (v4, v6, v7). */
    public static boolean isWindowed(String name) {
        return "v4".equals(name) || "v6".equals(name) || "v7".equals(name);
    }

    /** True for the models with one slot per object and the sense flags (v5, v6, v7). */
    public static boolean hasObjectSlots(String name) {
        return "v5".equals(name) || "v6".equals(name) || "v7".equals(name);
    }

    /** Cycles of history the model reads. */
    public static int historyLength(String name) {
        return isWindowed(name) ? SceneEncoding.HISTORY_WINDOW : 1;
    }

    /** Numbers per slot of the model's input. */
    public static int features(String name) {
        return hasObjectSlots(name) ? ObjectSceneEncoding.FEATURES : SceneEncoding.FEATURES;
    }
}
