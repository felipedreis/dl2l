package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

/**
 * The objects of the scene a plan starts from, one per slot, in candidate-set order (duplicates removed, at most
 * {@link SceneEncoding#MAX_SLOTS}). They do not change during the search: every predicted scene of the plan refers to its objects by
 * slot and shares this one instance. The arrays are written once, when the plan's first scene is built, and only read afterwards.
 *
 * @param count         slots in use
 * @param typeIndex     the model's type index of each slot's object ({@link SceneEncoding#TYPE_NAMES})
 * @param objectType    each slot's object type, for the affordance rules
 * @param objectId      each slot's object id, to find it again in a later cycle's candidate set
 * @param candidateRank the rank in the cycle's candidate set each slot came from
 */
record SceneObjects(int count, int[] typeIndex, WorldObjectType[] objectType, SequentialId[] objectId, int[] candidateRank) {

    /** True for the creature's own entry, which the models leave unchanged. */
    boolean isSelf(int slot) {
        return typeIndex[slot] == SceneEncoding.SELF_TYPE;
    }
}
