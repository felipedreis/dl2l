package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.creature.ml.ObjectSceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelScales;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;

/**
 * Compares the changes the model predicted since a plan was made with the changes observed now, over the whole scene and the
 * drives: for every object of the plan's first scene its presence, and, while it is both predicted and seen, its distance,
 * bearing (sine, cosine) and contact; then the four drives. For v5/v6 an object is read as its scene slot (geometry of its first sight
 * or smell entry, else the touch placeholder; contact of any entry). Each change is divided by the model's own one-step scale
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

    /** The object of a slot as the creature sees it now: geometry and contact read as the model's scene reads them. */
    private record Observed(double distance, double sine, double cosine, boolean contact) {

        /** v3/v4: the object's first entry. */
        static Observed ofEntry(Perception entry, WorldObjectType type) {
            return new Observed(entry.distance, Math.sin(entry.angle), Math.cos(entry.angle),
                    entry.distance <= FullAppraisal.contactDistance(type));
        }

        /** v5/v6: the object's merged slot (geometry of its first sight or smell entry, contact of any entry). */
        static Observed ofObject(ObjectSceneEncoding.ObjectSlot object) {
            SceneEncoding.Slot slot = object.slot();
            return new Observed(slot.distance(), slot.sine(), slot.cosine(), slot.contact());
        }
    }

    /** The match between what was predicted for now ({@code expected}) and what the creature sees now. */
    static PredictionMatch compare(SceneState start, SceneState expected, List<Perception> candidates, double[] levels,
                                   SceneModelScales scales) {
        PredictionComparison changes = new PredictionComparison(start.objects.count() * VALUES_PER_OBJECT + DRIVES);
        Map<SequentialId, ObjectSceneEncoding.ObjectSlot> objectsNow = start.objects.objectSlots() ? objectsOf(candidates) : null;
        for (int slot = 0; slot < start.objects.count(); slot++) {
            if (start.present[slot]) changes.addObject(start, expected, slot, observedNow(start, slot, candidates, objectsNow), scales);
        }
        for (int drive = 0; drive < DRIVES; drive++) {
            changes.add((expected.driveLevels[drive] - start.driveLevels[drive]) / scales.driveChange(drive),
                    (levels[drive] - start.driveLevels[drive]) / scales.driveChange(drive));
        }
        return changes.match();
    }

    /** The v5/v6 objects of a candidate list by id. */
    private static Map<SequentialId, ObjectSceneEncoding.ObjectSlot> objectsOf(List<Perception> candidates) {
        Map<SequentialId, ObjectSceneEncoding.ObjectSlot> byId = new HashMap<>();
        for (ObjectSceneEncoding.ObjectSlot object : ObjectSceneEncoding.slotsOf(candidates).slots()) byId.put(object.objectId(), object);
        return byId;
    }

    /** The object in {@code slot} as seen now (v3/v4: its first candidate; v5/v6: its merged slot), null when it is no longer seen. */
    private static Observed observedNow(SceneState start, int slot, List<Perception> candidates,
                                        Map<SequentialId, ObjectSceneEncoding.ObjectSlot> objectsNow) {
        SequentialId objectId = start.objects.objectId()[slot];
        if (objectId == null) return null;
        if (objectsNow != null) {
            ObjectSceneEncoding.ObjectSlot object = objectsNow.get(objectId);
            return object == null ? null : Observed.ofObject(object);
        }
        for (Perception candidate : candidates) {
            if (objectId.equals(candidate.id)) return Observed.ofEntry(candidate, start.objects.objectType()[slot]);
        }
        return null;
    }

    private void addObject(SceneState start, SceneState expected, int slot, Observed seen, SceneModelScales scales) {
        add(expected.present[slot] ? 0.0 : -1.0, seen != null ? 0.0 : -1.0);
        if (start.objects.isSelf(slot) || !expected.present[slot] || seen == null) return;
        add((expected.distance[slot] - start.distance[slot]) / scales.distance(), (seen.distance() - start.distance[slot]) / scales.distance());
        add((expected.sine[slot] - start.sine[slot]) / scales.sine(), (seen.sine() - start.sine[slot]) / scales.sine());
        add((expected.cosine[slot] - start.cosine[slot]) / scales.cosine(), (seen.cosine() - start.cosine[slot]) / scales.cosine());
        add(indicator(expected.contact[slot]) - indicator(start.contact[slot]), indicator(seen.contact()) - indicator(start.contact[slot]));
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
