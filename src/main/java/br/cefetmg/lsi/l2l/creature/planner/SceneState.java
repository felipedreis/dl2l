package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.ObjectSceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.ArrayList;
import java.util.List;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.MAX_SLOTS;

/**
 * The whole scene at one point of a rollout, real (the plan's first scene) or predicted by the model: per slot the object's
 * distance, bearing (sine, cosine), contact and whether it is still there; the four drives; and the creature's recent history as
 * the model reads it (acts and drive changes, newest first, one entry for v3/v5 and 24 for v4/v6). The objects' sense flags (v5/v6)
 * are not predicted and live, fixed, in {@link #objects}.
 *
 * <p>A small final class with flat arrays rather than a record or one object per slot: a plan builds a few thousand of these, each
 * a copy of its parent with the model's predicted change written in ({@link #copy()} then write, never shared after that), so the
 * arrays are allocated once per scene and written in place. A record with array components would look immutable without being so.
 * The objects themselves (types, ids) never change in a plan and are shared through {@link #objects}.
 */
final class SceneState {

    private static final int SENSE_COUNT = 3;

    final SceneObjects objects;
    final double[] distance;
    final double[] sine;
    final double[] cosine;
    final boolean[] contact;
    final boolean[] present;
    final double[] driveLevels;
    final long[] pastActions;
    final float[] pastDriveChanges;

    private SceneState(SceneObjects objects, double[] distance, double[] sine, double[] cosine, boolean[] contact, boolean[] present,
                       double[] driveLevels, long[] pastActions, float[] pastDriveChanges) {
        this.objects = objects;
        this.distance = distance;
        this.sine = sine;
        this.cosine = cosine;
        this.contact = contact;
        this.present = present;
        this.driveLevels = driveLevels;
        this.pastActions = pastActions;
        this.pastDriveChanges = pastDriveChanges;
    }

    /** A copy whose arrays the caller may overwrite with a predicted change; the objects are shared. */
    SceneState copy() {
        return new SceneState(objects, distance.clone(), sine.clone(), cosine.clone(), contact.clone(), present.clone(),
                driveLevels.clone(), pastActions.clone(), pastDriveChanges.clone());
    }

    /** Cycles of history this scene carries (1 for v3, 24 for v4). */
    int historyLength() {
        return pastActions.length;
    }

    /** The perception the creature would have of the object in {@code slot} in this scene, for its affordance rules. */
    Perception perceptionOf(int slot) {
        return new Perception(objects.objectType()[slot], objects.objectId()[slot], distance[slot], Math.atan2(sine[slot], cosine[slot]));
    }

    /**
     * The real scene of this cycle as v3/v4 read it: the candidates the model knows, in candidate-set order, one slot per object (its
     * first entry), at most {@link SceneEncoding#MAX_SLOTS}; null when there is none.
     */
    static SceneState observed(List<Perception> candidates, double[] levels, long cycle, SceneHistory history, int historyLength) {
        return observed(candidates, levels, cycle, history, historyLength, false);
    }

    /**
     * The real scene of this cycle: with {@code objectSlots} (v5/v6) one slot per object with its entries merged and its sense flags
     * ({@link ObjectSceneEncoding}), otherwise as v3/v4 read it; at most {@link SceneEncoding#MAX_SLOTS} objects in the order of their
     * first entry; null when there is none.
     */
    static SceneState observed(List<Perception> candidates, double[] levels, long cycle, SceneHistory history, int historyLength,
                               boolean objectSlots) {
        List<ObjectSceneEncoding.ObjectSlot> slots = objectSlots ? ObjectSceneEncoding.slotsOf(candidates).slots() : firstEntrySlots(candidates);
        int count = Math.min(slots.size(), MAX_SLOTS);
        if (count == 0) return null;
        SceneObjects objects = new SceneObjects(count, new int[MAX_SLOTS], new WorldObjectType[MAX_SLOTS], new SequentialId[MAX_SLOTS],
                new int[MAX_SLOTS], objectSlots, new boolean[MAX_SLOTS][SENSE_COUNT]);
        SceneState scene = new SceneState(objects, new double[MAX_SLOTS], new double[MAX_SLOTS], new double[MAX_SLOTS],
                new boolean[MAX_SLOTS], new boolean[MAX_SLOTS], levels.clone(), new long[historyLength], new float[historyLength * DRIVES]);
        for (int slot = 0; slot < count; slot++) scene.fillSlot(slot, slots.get(slot));
        for (int lag = 1; lag <= historyLength; lag++) {
            history.token(cycle, lag, levels, scene.pastActions, lag - 1, scene.pastDriveChanges, (lag - 1) * DRIVES);
        }
        return scene;
    }

    /** The v3/v4 slots ({@link SceneEncoding#slotsOf}: the first entry of each object) in the form of object slots with no sense flags. */
    private static List<ObjectSceneEncoding.ObjectSlot> firstEntrySlots(List<Perception> candidates) {
        SceneEncoding.SceneSlots slots = SceneEncoding.slotsOf(candidates);
        List<ObjectSceneEncoding.ObjectSlot> objects = new ArrayList<>(slots.slots().size());
        for (int slot = 0; slot < slots.slots().size(); slot++) {
            int rank = slots.candidateRankOfSlot().get(slot);
            Perception first = candidates.get(rank);
            objects.add(new ObjectSceneEncoding.ObjectSlot(slots.slots().get(slot), first.objectType.getOrElse(null), first.id,
                    false, false, false, rank, rank));
        }
        return objects;
    }

    private void fillSlot(int slot, ObjectSceneEncoding.ObjectSlot object) {
        SceneEncoding.Slot encoded = object.slot();
        objects.typeIndex()[slot] = encoded.typeIndex();
        objects.objectType()[slot] = object.objectType();
        objects.objectId()[slot] = object.objectId();
        objects.candidateRank()[slot] = object.executionRank();
        objects.senses()[slot][SceneObjects.SEES] = object.sees();
        objects.senses()[slot][SceneObjects.SMELLS] = object.smells();
        objects.senses()[slot][SceneObjects.TOUCHES] = object.touches();
        distance[slot] = encoded.distance();
        sine[slot] = encoded.sine();
        cosine[slot] = encoded.cosine();
        contact[slot] = encoded.contact();
        present[slot] = true;
    }
}
