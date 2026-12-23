package br.cefetmg.lsi.l2l.creature.ml;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.components.FullAppraisal;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How a scene is encoded for the scene world models (ml/scene/data.py and ml/scene/model.py): the object types and acts the models
 * know, the slot of one perceived object, and its feature row. Shared by the shadow ({@link SceneShadow}) and the planner, so the
 * scene the planner rolls forward is built exactly as the scene the models were trained on.
 */
public final class SceneEncoding {

    /** Object types in the models' one-hot order; the last one is the creature itself. */
    public static final List<String> TYPE_NAMES = List.of("RED_APPLE", "GREEN_APPLE", "GRAY_APPLE", "CACTUS", "ALOE", "self");
    /** Type index of the creature's own entry: the models leave it unchanged. */
    public static final int SELF_TYPE = TYPE_NAMES.size() - 1;
    /** Acts in the models' action-index order. */
    public static final List<ActionType> ACTIONS = List.of(ActionType.APPROACH, ActionType.AVOID, ActionType.EAT, ActionType.ESCAPE,
            ActionType.OBSERVE, ActionType.SLEEP, ActionType.WANDER);
    /** Slots per scene: the models take at most this many objects, the target first. */
    public static final int MAX_SLOTS = 12;
    /** Features per slot: six type one-hots, near and far distance, sine, cosine, contact. */
    public static final int FEATURES = 11;
    /** Drives, in hunger, sleep, pain, tedium order. */
    public static final int DRIVES = 4;
    /** Cycles of history the windowed model (v4) takes; v3 takes one. */
    public static final int HISTORY_WINDOW = 24;
    /** Range of vision: distances are encoded and predicted in units of it. */
    public static final double VISION_RANGE = 150.0;
    /** Scale the models apply to the drive levels inside the module; the levels go in raw. */
    public static final double DRIVE_SCALE = 3.5;
    /** Geometry outputs per slot: change of distance, of sine, of cosine. */
    public static final int GEOMETRY_OUTPUTS = 3;

    private static final int NEAR_FEATURE = 6;
    private static final int FAR_FEATURE = 7;
    private static final int SINE_FEATURE = 8;
    private static final int COSINE_FEATURE = 9;
    private static final int CONTACT_FEATURE = 10;
    /** Distances beyond vision are encoded in units of this (ml/scene/model.py). */
    private static final double FAR_UNIT = 1000.0;
    /** The far feature saturates here (ml/scene/model.py). */
    private static final double FAR_CEILING = 2.0;

    private SceneEncoding() { }

    /** The model's index of an act, -1 when the models do not know it. */
    public static int actionIndex(ActionType action) {
        return ACTIONS.indexOf(action);
    }

    /** One slot of the scene: type index, distance, sine and cosine of the bearing, contact. */
    public record Slot(int typeIndex, double distance, double sine, double cosine, boolean contact) {

        /** The slot of a perception, null when its type is unknown to the models. */
        public static Slot of(Perception perception) {
            WorldObjectType type = perception.objectType.getOrElse(null);
            if (type == null) return null;
            int typeIndex = TYPE_NAMES.indexOf(type.name());
            if (typeIndex < 0) return null;
            if (type instanceof Self) return new Slot(typeIndex, 0.0, 0.0, 0.0, false);
            return new Slot(typeIndex, perception.distance, Math.sin(perception.angle), Math.cos(perception.angle),
                    perception.distance <= FullAppraisal.contactDistance(type));
        }
    }

    /**
     * The slots of a candidate set as the training data has them: one per object, the first of any duplicates (the logged candidate
     * sets can hold an object twice, by touch and by sight, and the training data keeps the first). {@code candidateRankOfSlot.get(s)}
     * is the candidate rank slot s came from; {@code slotOfCandidate[r]} is the slot of candidate r (-1: unknown type).
     */
    public record SceneSlots(List<Slot> slots, List<Integer> candidateRankOfSlot, int[] slotOfCandidate) { }

    /** The deduplicated slots of a candidate set, in candidate-set order. */
    public static SceneSlots slotsOf(List<Perception> candidates) {
        List<Slot> slots = new ArrayList<>();
        List<Integer> candidateRankOfSlot = new ArrayList<>();
        int[] slotOfCandidate = new int[candidates.size()];
        Map<SequentialId, Integer> slotOfObject = new HashMap<>();
        for (int rank = 0; rank < candidates.size(); rank++) {
            Perception perception = candidates.get(rank);
            slotOfCandidate[rank] = -1;
            Slot slot = Slot.of(perception);
            if (slot == null) continue;
            Integer earlierSlot = perception.id != null ? slotOfObject.get(perception.id) : null;
            if (earlierSlot != null) {
                slotOfCandidate[rank] = earlierSlot;
                continue;
            }
            slotOfCandidate[rank] = slots.size();
            if (perception.id != null) slotOfObject.put(perception.id, slots.size());
            slots.add(slot);
            candidateRankOfSlot.add(rank);
        }
        return new SceneSlots(slots, candidateRankOfSlot, slotOfCandidate);
    }

    /** Writes the feature row of {@code featurise} (ml/scene/model.py) for one slot at {@code offset}; the row must be zero. */
    public static void featurise(Slot slot, float[] features, int offset) {
        features[offset + slot.typeIndex()] = 1f;
        features[offset + NEAR_FEATURE] = (float) Math.min(1.0, Math.max(0.0, slot.distance() / VISION_RANGE));
        features[offset + FAR_FEATURE] = (float) Math.min(FAR_CEILING, Math.max(0.0, (slot.distance() - VISION_RANGE) / FAR_UNIT));
        features[offset + SINE_FEATURE] = (float) slot.sine();
        features[offset + COSINE_FEATURE] = (float) slot.cosine();
        features[offset + CONTACT_FEATURE] = slot.contact() ? 1f : 0f;
    }
}
