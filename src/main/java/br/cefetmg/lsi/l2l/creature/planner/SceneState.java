package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.List;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.MAX_SLOTS;

/**
 * The whole scene at one point of a rollout, real (the plan's first scene) or predicted by the model: per slot the object's
 * distance, bearing (sine, cosine), contact and whether it is still there; the four drives; and the creature's recent history as
 * the model reads it (acts and drive changes, newest first, one entry for v3 and 24 for v4).
 *
 * <p>A small final class with flat arrays rather than a record or one object per slot: a plan builds a few thousand of these, each
 * a copy of its parent with the model's predicted change written in ({@link #copy()} then write, never shared after that), so the
 * arrays are allocated once per scene and written in place. A record with array components would look immutable without being so.
 * The objects themselves (types, ids) never change in a plan and are shared through {@link #objects}.
 */
final class SceneState {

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
     * The real scene of this cycle: the candidates the model knows, in candidate-set order, one slot per object, at most
     * {@link SceneEncoding#MAX_SLOTS}; null when there is none.
     */
    static SceneState observed(List<Perception> candidates, double[] levels, long cycle, SceneHistory history, int historyLength) {
        SceneEncoding.SceneSlots slots = SceneEncoding.slotsOf(candidates);
        int count = Math.min(slots.slots().size(), MAX_SLOTS);
        if (count == 0) return null;
        SceneObjects objects = new SceneObjects(count, new int[MAX_SLOTS], new WorldObjectType[MAX_SLOTS], new SequentialId[MAX_SLOTS],
                new int[MAX_SLOTS]);
        SceneState scene = new SceneState(objects, new double[MAX_SLOTS], new double[MAX_SLOTS], new double[MAX_SLOTS],
                new boolean[MAX_SLOTS], new boolean[MAX_SLOTS], levels.clone(), new long[historyLength], new float[historyLength * DRIVES]);
        for (int slot = 0; slot < count; slot++) {
            scene.fillSlot(slot, slots.slots().get(slot), candidates, slots.candidateRankOfSlot().get(slot));
        }
        for (int lag = 1; lag <= historyLength; lag++) {
            history.token(cycle, lag, levels, scene.pastActions, lag - 1, scene.pastDriveChanges, (lag - 1) * DRIVES);
        }
        return scene;
    }

    private void fillSlot(int slot, SceneEncoding.Slot encoded, List<Perception> candidates, int candidateRank) {
        Perception perception = candidates.get(candidateRank);
        objects.typeIndex()[slot] = encoded.typeIndex();
        objects.objectType()[slot] = perception.objectType.getOrElse(null);
        objects.objectId()[slot] = perception.id;
        objects.candidateRank()[slot] = candidateRank;
        distance[slot] = encoded.distance();
        sine[slot] = encoded.sine();
        cosine[slot] = encoded.cosine();
        contact[slot] = encoded.contact();
        present[slot] = true;
    }
}
