package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelScales;

import java.util.List;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;

/**
 * Compares the changes the model predicted since a plan was made with the changes observed now, over the whole scene and the
 * drives: for every object of the plan's first scene its presence, and, while it is both predicted and seen, its distance,
 * bearing (sine, cosine) and contact; then the four drives. Each change is divided by the model's own one-step scale
 * ({@link SceneModelScales}), so 1 is one typical one-step change and drives and geometry weigh alike.
 */
final class PredictionComparison {

    /** Variance below which a vector counts as having no variation, and its correlation as undefined. */
    static final double MIN_VARIANCE = 1e-12;
    /** Values per object: presence, then distance, sine, cosine and contact while it is predicted and seen. */
    private static final int VALUES_PER_OBJECT = 5;

    private final double[] predicted;
    private final double[] observed;
    private int size;

    private PredictionComparison(int capacity) {
        predicted = new double[capacity];
        observed = new double[capacity];
    }

    /** The match between what was predicted for now ({@code expected}) and what the creature sees now. */
    static PredictionMatch compare(SceneState start, SceneState expected, List<Perception> candidates, double[] levels,
                                   SceneModelScales scales) {
        PredictionComparison changes = new PredictionComparison(start.objects.count() * VALUES_PER_OBJECT + DRIVES);
        for (int slot = 0; slot < start.objects.count(); slot++) {
            if (start.present[slot]) changes.addObject(start, expected, slot, observedNow(start, slot, candidates), scales);
        }
        for (int drive = 0; drive < DRIVES; drive++) {
            changes.add((expected.driveLevels[drive] - start.driveLevels[drive]) / scales.driveChange(drive),
                    (levels[drive] - start.driveLevels[drive]) / scales.driveChange(drive));
        }
        return changes.match();
    }

    /** The first candidate that is the object in {@code slot}, null when it is no longer seen. */
    private static Perception observedNow(SceneState start, int slot, List<Perception> candidates) {
        for (Perception candidate : candidates) {
            if (start.objects.objectId()[slot] != null && start.objects.objectId()[slot].equals(candidate.id)) return candidate;
        }
        return null;
    }

    private void addObject(SceneState start, SceneState expected, int slot, Perception seen, SceneModelScales scales) {
        add(expected.present[slot] ? 0.0 : -1.0, seen != null ? 0.0 : -1.0);
        if (start.objects.isSelf(slot) || !expected.present[slot] || seen == null) return;
        add((expected.distance[slot] - start.distance[slot]) / scales.distance(), (seen.distance - start.distance[slot]) / scales.distance());
        add((expected.sine[slot] - start.sine[slot]) / scales.sine(), (Math.sin(seen.angle) - start.sine[slot]) / scales.sine());
        add((expected.cosine[slot] - start.cosine[slot]) / scales.cosine(), (Math.cos(seen.angle) - start.cosine[slot]) / scales.cosine());
        boolean contactNow = seen.distance <= FullAppraisal.contactDistance(start.objects.objectType()[slot]);
        add(indicator(expected.contact[slot]) - indicator(start.contact[slot]), indicator(contactNow) - indicator(start.contact[slot]));
    }

    private static double indicator(boolean value) {
        return value ? 1.0 : 0.0;
    }

    private void add(double predictedChange, double observedChange) {
        predicted[size] = predictedChange;
        observed[size] = observedChange;
        size++;
    }

    private PredictionMatch match() {
        double squaredError = 0;
        double squaredObserved = 0;
        for (int index = 0; index < size; index++) {
            squaredError += (observed[index] - predicted[index]) * (observed[index] - predicted[index]);
            squaredObserved += observed[index] * observed[index];
        }
        return new PredictionMatch(correlation(predicted, observed, size), squaredError / size, squaredObserved / size);
    }

    /** Pearson correlation of the first {@code length} values of two vectors, NaN when either has no variation. */
    static double correlation(double[] first, double[] second, int length) {
        double firstMean = 0;
        double secondMean = 0;
        for (int index = 0; index < length; index++) {
            firstMean += first[index];
            secondMean += second[index];
        }
        firstMean /= length;
        secondMean /= length;
        double covariance = 0;
        double firstVariance = 0;
        double secondVariance = 0;
        for (int index = 0; index < length; index++) {
            double firstDeviation = first[index] - firstMean;
            double secondDeviation = second[index] - secondMean;
            covariance += firstDeviation * secondDeviation;
            firstVariance += firstDeviation * firstDeviation;
            secondVariance += secondDeviation * secondDeviation;
        }
        if (firstVariance < MIN_VARIANCE || secondVariance < MIN_VARIANCE) return Double.NaN;
        return covariance / Math.sqrt(firstVariance * secondVariance);
    }
}
