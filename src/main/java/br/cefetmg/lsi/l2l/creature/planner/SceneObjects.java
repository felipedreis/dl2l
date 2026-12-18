package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.ml.ObjectSceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

/**
 * The objects of the scene a plan starts from, one per slot, in candidate-set order (at most {@link SceneEncoding#MAX_SLOTS}). They do
 * not change during the search: every predicted scene of the plan refers to its objects by slot and shares this one instance. The
 * arrays are written once, when the plan's first scene is built, and only read afterwards.
 *
 * <p>For v3/v4 a slot is the object's first entry ({@link SceneEncoding}) and the sense flags are all false; for v5/v6
 * ({@code objectSlots}) a slot merges the object's entries and carries its sense flags ({@link ObjectSceneEncoding}), which the model
 * does not predict: they stay as they were in the first scene for the whole plan.
 *
 * @param count         slots in use
 * @param typeIndex     the model's type index of each slot's object ({@link SceneEncoding#TYPE_NAMES})
 * @param objectType    each slot's object type, for the affordance rules
 * @param objectId      each slot's object id, to find it again in a later cycle's candidate set
 * @param candidateRank the rank in the cycle's candidate set of the entry the slot's acts are executed on (v3/v4: the object's first
 *                      entry; v5/v6: its execution entry, {@link ObjectSceneEncoding.ObjectSlot#executionRank()})
 * @param objectSlots   true for the v5/v6 scene (14 numbers per slot, sense flags)
 * @param senses        per slot whether a sight, a smell and a touch entry report the object ({@code senses[slot][sense]})
 */
record SceneObjects(int count, int[] typeIndex, WorldObjectType[] objectType, SequentialId[] objectId, int[] candidateRank,
                    boolean objectSlots, boolean[][] senses) {

    static final int SEES = 0;
    static final int SMELLS = 1;
    static final int TOUCHES = 2;

    /** True for the creature's own entry, which the models leave unchanged. */
    boolean isSelf(int slot) {
        return typeIndex[slot] == SceneEncoding.SELF_TYPE;
    }

    /** Numbers per slot of the model's input. */
    int featureCount() {
        return objectSlots ? ObjectSceneEncoding.FEATURES : SceneEncoding.FEATURES;
    }

    /** Writes the feature row of {@code slot} at the given geometry and contact into {@code features} at {@code offset}. */
    void featurise(int slot, SceneEncoding.Slot geometry, float[] features, int offset) {
        if (objectSlots) {
            boolean[] flags = senses[slot];
            ObjectSceneEncoding.featurise(geometry, flags[SEES], flags[SMELLS], flags[TOUCHES], features, offset);
        } else {
            SceneEncoding.featurise(geometry, features, offset);
        }
    }
}
