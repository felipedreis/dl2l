package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.common.Constants;
import com.typesafe.config.Config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The levels a creature's drives may start at ({@code simulation.initialDrives}, docs/experiments/a6_collect3_recipe.md):
 * each configured drive is born uniform in its [min, max]. A drive that is not configured, and every drive when the block is
 * absent, starts at {@link Constants#MIN_AROUSAL_LEVEL} as before.
 */
public final class InitialDrives {

    public static final InitialDrives NONE = new InitialDrives(Map.of());

    /** The drives that can be configured, in the order they are drawn. */
    private static final List<String> NAMES = List.of(Constants.HUNGER, Constants.SLEEP, Constants.PAIN, Constants.TEDIUM);

    /** The drives that kill at the maximum level; pain and tedium do not. */
    private static final List<String> LETHAL = List.of(Constants.HUNGER, Constants.SLEEP);

    private record Range(double min, double max) { }

    private final Map<String, Range> ranges;

    private InitialDrives(Map<String, Range> ranges) {
        this.ranges = ranges;
    }

    /**
     * @param block the {@code initialDrives} block: one {@code {min, max}} object per drive
     * @throws IllegalArgumentException on an unknown drive or a range outside [MIN_AROUSAL_LEVEL, MAX_AROUSAL_LEVEL], where
     *                                  hunger and sleep must also stay below the maximum
     */
    public static InitialDrives from(Config block) {
        for (String name : block.root().keySet()) {
            if (!NAMES.contains(name)) {
                throw new IllegalArgumentException("simulation.initialDrives." + name + " is not one of " + NAMES);
            }
        }
        Map<String, Range> ranges = new LinkedHashMap<>();
        for (String name : NAMES) {
            if (!block.hasPath(name)) continue;
            double min = block.getDouble(name + ".min");
            double max = block.getDouble(name + ".max");
            boolean belowTop = LETHAL.contains(name) ? max < Constants.MAX_AROUSAL_LEVEL : max <= Constants.MAX_AROUSAL_LEVEL;
            if (!(min >= Constants.MIN_AROUSAL_LEVEL && min <= max && belowTop)) {
                throw new IllegalArgumentException("simulation.initialDrives." + name + " needs " + Constants.MIN_AROUSAL_LEVEL
                        + " <= min <= max " + (LETHAL.contains(name) ? "< " : "<= ") + Constants.MAX_AROUSAL_LEVEL
                        + ", got min " + min + " and max " + max);
            }
            ranges.put(name, new Range(min, max));
        }
        return new InitialDrives(ranges);
    }

    /** One level per configured drive; the same seed gives the same levels. */
    public Map<String, Double> draw(long seed) {
        Random random = new Random(seed);
        Map<String, Double> levels = new LinkedHashMap<>();
        ranges.forEach((name, range) -> levels.put(name, range.min() + random.nextDouble() * (range.max() - range.min())));
        return Collections.unmodifiableMap(levels);
    }
}
