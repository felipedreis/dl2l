package br.cefetmg.lsi.l2l.creature.ml;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The scene of the models v5 and v6 (ml/scene/data_objects.py, docs/experiments/a6_scene_v5_recipe.md, section 2): one slot per
 * OBJECT of the candidate list, whose entries (one per sense that reports the object: SEEING, SMELLING, TOUCHING) are merged:
 * <ul>
 *   <li>flags sees, smells, touches: which senses report the object (all false for the creature's own entry);</li>
 *   <li>geometry (distance, bearing) from the object's first sight or smell entry in arrival (rank) order; an object reported by touch
 *       only gets the touch placeholder, distance 0 and angle 0 (sine 0, cosine 1); the self entry has distance, sine and cosine 0;</li>
 *   <li>contact: true if any entry of the object is within the object's contact distance (the logged {@code contact});</li>
 *   <li>order: the objects in the order of their first entry; the target is put first when a model row is written.</li>
 * </ul>
 * Each slot's feature row has {@link #FEATURES} numbers: the 11 of v3/v4 ({@link SceneEncoding#featurise}) and the three flags.
 *
 * <p><b>Execution entry.</b> The models act on an object, the creature acts on an entry of its list. The entry an (act, object) of
 * these models is executed on is the one whose geometry the slot uses: the object's first sight or smell entry, else its first entry
 * (the touch entry, or the self entry). Its rank is {@link ObjectSlot#executionRank()}.
 *
 * <p>Entries the Python builder cannot place are left out, as there: an entry without an id (the builder groups by object key) and an
 * entry of a type the models do not know. {@link SceneEncoding} (v3, v4: one slot per object, first entry kept, no flags) is unchanged.
 */
public final class ObjectSceneEncoding {

    /** Features per slot: the 11 of v3/v4, then sees, smells, touches. */
    public static final int FEATURES = SceneEncoding.FEATURES + 3;
    private static final int SEES_FEATURE = SceneEncoding.FEATURES;
    private static final int SMELLS_FEATURE = SceneEncoding.FEATURES + 1;
    private static final int TOUCHES_FEATURE = SceneEncoding.FEATURES + 2;

    private ObjectSceneEncoding() { }

    /**
     * One object of the scene.
     *
     * @param slot          type index, geometry and contact, as the models read them
     * @param objectType    the object's type (of its first entry)
     * @param objectId      the object's id
     * @param sees          a SEEING entry reports it
     * @param smells        a SMELLING entry reports it
     * @param touches       a TOUCHING entry reports it
     * @param firstRank     the rank of its first entry
     * @param executionRank the rank of the entry its acts are executed on (first sight or smell entry, else its first entry)
     */
    public record ObjectSlot(SceneEncoding.Slot slot, WorldObjectType objectType, SequentialId objectId, boolean sees, boolean smells,
                             boolean touches, int firstRank, int executionRank) { }

    /**
     * The objects of a candidate list, in the order of their first entry; {@code slotOfCandidate[r]} is the slot of candidate r (-1 when
     * the entry is left out).
     */
    public record ObjectSlots(List<ObjectSlot> slots, int[] slotOfCandidate) { }

    /** Entries of one object, gathered in rank order while the list is read. */
    private static final class Gathered {
        private final WorldObjectType objectType;
        private final int typeIndex;
        private final SequentialId objectId;
        private final int firstRank;
        private int geometryRank = -1;
        private boolean sees;
        private boolean smells;
        private boolean touches;
        private boolean contact;

        Gathered(WorldObjectType objectType, int typeIndex, SequentialId objectId, int firstRank) {
            this.objectType = objectType;
            this.typeIndex = typeIndex;
            this.objectId = objectId;
            this.firstRank = firstRank;
        }

        void add(Perception entry, int rank) {
            InteractionState sense = entry.state;
            sees |= sense == InteractionState.SEEING;
            smells |= sense == InteractionState.SMELLING;
            touches |= sense == InteractionState.TOUCHING;
            boolean hasGeometry = sense == InteractionState.SEEING || sense == InteractionState.SMELLING;
            if (hasGeometry && geometryRank < 0) geometryRank = rank;
            contact |= entry.distance <= FullAppraisal.contactDistance(objectType);
        }

        ObjectSlot toSlot(List<Perception> candidates) {
            if (objectType instanceof Self) {
                return new ObjectSlot(new SceneEncoding.Slot(typeIndex, 0.0, 0.0, 0.0, false), objectType, objectId, false, false, false,
                        firstRank, firstRank);
            }
            double distance = 0.0;
            double angle = 0.0;
            if (geometryRank >= 0) {
                distance = candidates.get(geometryRank).distance;
                angle = candidates.get(geometryRank).angle;
            }
            SceneEncoding.Slot slot = new SceneEncoding.Slot(typeIndex, distance, Math.sin(angle), Math.cos(angle), contact);
            return new ObjectSlot(slot, objectType, objectId, sees, smells, touches, firstRank, geometryRank >= 0 ? geometryRank : firstRank);
        }
    }

    /** The objects of a candidate list (in decision_percepts rank order), one slot each, in the order of their first entry. */
    public static ObjectSlots slotsOf(List<Perception> candidates) {
        List<Gathered> gathered = new ArrayList<>();
        Map<SequentialId, Integer> slotOfObject = new HashMap<>();
        int[] slotOfCandidate = new int[candidates.size()];
        for (int rank = 0; rank < candidates.size(); rank++) {
            slotOfCandidate[rank] = -1;
            Perception entry = candidates.get(rank);
            WorldObjectType type = entry.objectType.getOrElse(null);
            int typeIndex = type == null ? -1 : SceneEncoding.TYPE_NAMES.indexOf(type.name());
            if (entry.id == null || typeIndex < 0) continue;
            Integer slot = slotOfObject.get(entry.id);
            if (slot == null) {
                slot = gathered.size();
                slotOfObject.put(entry.id, slot);
                gathered.add(new Gathered(type, typeIndex, entry.id, rank));
            }
            gathered.get(slot).add(entry, rank);
            slotOfCandidate[rank] = slot;
        }
        List<ObjectSlot> slots = new ArrayList<>(gathered.size());
        for (Gathered object : gathered) slots.add(object.toSlot(candidates));
        return new ObjectSlots(slots, slotOfCandidate);
    }

    /** The rank of the entry an act on the object {@code objectId} is executed on in this candidate list, -1 when the object is not in it. */
    public static int executionRankOf(SequentialId objectId, List<Perception> candidates) {
        if (objectId == null) return -1;
        ObjectSlots scene = slotsOf(candidates);
        for (ObjectSlot slot : scene.slots()) {
            if (objectId.equals(slot.objectId())) return slot.executionRank();
        }
        return -1;
    }

    /**
     * Writes the 14-number feature row of {@code featurise_objects} (ml/scene/model_objects.py) at {@code offset}; the row must be zero.
     */
    public static void featurise(SceneEncoding.Slot slot, boolean sees, boolean smells, boolean touches, float[] features, int offset) {
        SceneEncoding.featurise(slot, features, offset);
        features[offset + SEES_FEATURE] = sees ? 1f : 0f;
        features[offset + SMELLS_FEATURE] = smells ? 1f : 0f;
        features[offset + TOUCHES_FEATURE] = touches ? 1f : 0f;
    }

    /** {@link #featurise(SceneEncoding.Slot, boolean, boolean, boolean, float[], int)} of one object. */
    public static void featurise(ObjectSlot object, float[] features, int offset) {
        featurise(object.slot(), object.sees(), object.smells(), object.touches(), features, offset);
    }
}
