package br.cefetmg.lsi.l2l.creature.arbiter;

import br.cefetmg.lsi.l2l.common.Constants;

import java.util.Arrays;

/**
 * Homeostatic deficit and the value of a drive outcome, as in the uncertainty arbitration
 * paper (section 4.1).
 *
 * <p>For a drive-level vector {@code H} with set points {@code H*} and weights {@code w}:
 * <ul>
 *   <li>deficit {@code d(H) = || w .* max(0, H - H*) ||_2}, the weighted distance above
 *       the set point;</li>
 *   <li>value {@code V(K | H) = d(H) - d(H + K)}, the deficit removed by an outcome
 *       {@code K} (negative when {@code K} raises a deficit).</li>
 * </ul>
 * Drives are indexed in the order of {@link FocusTracker#DRIVES}. {@code H + K} is not
 * clamped: the {@code max(0, .)} in the deficit already floors it, and clamping the
 * ceiling would hide the value of an outcome that overshoots.
 *
 * <p>Immutable and stateless, so it is safe to share between threads and components.
 */
public final class HomeostaticValue {

    private final double[] setPoint;
    private final double[] weights;

    /**
     * @param setPoint per-drive set point {@code H*}, in {@link FocusTracker#DRIVES} order
     * @param weights  per-drive weight {@code w}, same order and length as {@code setPoint}
     * @throws IllegalArgumentException if either array is null, they differ in length, a set
     *                                  point is not finite, or a weight is not finite and non-negative
     */
    public HomeostaticValue(double[] setPoint, double[] weights) {
        if (setPoint == null || weights == null) {
            throw new IllegalArgumentException("setPoint and weights must not be null");
        }
        if (setPoint.length != weights.length) {
            throw new IllegalArgumentException(
                    "setPoint has " + setPoint.length + " drives but weights has " + weights.length);
        }
        for (int i = 0; i < setPoint.length; i++) {
            if (!Double.isFinite(setPoint[i])) {
                throw new IllegalArgumentException("setPoint[" + i + "] is not finite: " + setPoint[i]);
            }
            if (!Double.isFinite(weights[i]) || weights[i] < 0) {
                throw new IllegalArgumentException("weights[" + i + "] must be finite and non-negative: " + weights[i]);
            }
        }
        this.setPoint = setPoint.clone();
        this.weights = weights.clone();
    }

    /**
     * Four drives in {@link FocusTracker#DRIVES} order, unit weights, shared set point H* =
     * {@link Constants#MIN_AROUSAL_LEVEL} (0.18, the lower edge of the homeostatic band of #59).
     * Retuning that constant moves the arbiter's set point too, by design: the paper defines H*
     * as that band edge.
     */
    public static HomeostaticValue defaults() {
        double[] setPoint = new double[FocusTracker.DRIVES.size()];
        double[] weights = new double[FocusTracker.DRIVES.size()];
        Arrays.fill(setPoint, Constants.MIN_AROUSAL_LEVEL);
        Arrays.fill(weights, 1.0);
        return new HomeostaticValue(setPoint, weights);
    }

    /** Number of drives this instance is configured for. */
    public int dimension() {
        return setPoint.length;
    }

    /**
     * @param driveLevels drive levels, one per configured drive
     * @return {@code || w .* max(0, h - H*) ||_2}
     * @throws IllegalArgumentException if {@code h} does not match the configured dimension
     *                                  or holds a non-finite level
     */
    public double deficit(double[] driveLevels) {
        checkInput(driveLevels, "h");
        return deficitUnchecked(driveLevels, null);
    }

    /**
     * @param outcome realized per-drive outcome (change in levels), one per configured drive
     * @param driveLevels drive levels before the outcome, one per configured drive
     * @return {@code d(h) - d(h + k)}: the deficit removed by {@code k}
     * @throws IllegalArgumentException if either array does not match the configured dimension
     *                                  or holds a non-finite entry
     */
    public double value(double[] outcome, double[] driveLevels) {
        checkInput(outcome, "k");
        checkInput(driveLevels, "h");
        return deficitUnchecked(driveLevels, null) - deficitUnchecked(driveLevels, outcome);
    }

    /** d(h + k), or d(h) when {@code k} is null, without allocating. */
    private double deficitUnchecked(double[] driveLevels, double[] outcome) {
        double sum = 0;
        for (int i = 0; i < setPoint.length; i++) {
            double level = outcome == null ? driveLevels[i] : driveLevels[i] + outcome[i];
            double weighted = weights[i] * Math.max(0, level - setPoint[i]);
            sum += weighted * weighted;
        }
        return Math.sqrt(sum);
    }

    private void checkInput(double[] vector, String name) {
        if (vector == null || vector.length != setPoint.length) {
            throw new IllegalArgumentException(
                    name + " must have " + setPoint.length + " entries, got " + (vector == null ? "null" : vector.length));
        }
        for (int i = 0; i < vector.length; i++) {
            if (!Double.isFinite(vector[i])) {
                throw new IllegalArgumentException(name + "[" + i + "] is not finite: " + vector[i]);
            }
        }
    }
}
