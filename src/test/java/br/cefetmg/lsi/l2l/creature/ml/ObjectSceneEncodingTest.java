package br.cefetmg.lsi.l2l.creature.ml;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The one-slot-per-object scene of v5/v6 built in Java as ml/scene/data_objects.py builds it (the cases of ml/tests/test_scene_data_objects.py
 * and the ones only the live creature has: entries without an id or of an unknown type).
 */
class ObjectSceneEncodingTest {

    private static final SequentialId CACTUS = new SequentialId(273L);
    private static final SequentialId ALOE = new SequentialId(565L);

    private static Perception cactus(double distance, double angle, InteractionState sense) {
        return new Perception(PlantType.CACTUS, CACTUS, distance, angle, sense);
    }

    /** The design example: the cactus seen (4.0, 2.38), smelled (4.0, 2.38) and touched (0, 0); the aloe smelled at (72.1, -2.48). */
    static List<Perception> designExample() {
        return List.of(cactus(4.0, 2.38, InteractionState.SEEING), cactus(4.0, 2.38, InteractionState.SMELLING),
                cactus(0.0, 0.0, InteractionState.TOUCHING), new Perception(PlantType.ALOE, ALOE, 72.1, -2.48, InteractionState.SMELLING));
    }

    @Test
    void theDesignExampleGivesTwoSlotsWithTheirFlagsGeometryAndContact() {
        ObjectSceneEncoding.ObjectSlots scene = ObjectSceneEncoding.slotsOf(designExample());
        assertEquals(2, scene.slots().size(), "two objects, not four entries");
        assertArrayEquals(new int[]{0, 0, 0, 1}, scene.slotOfCandidate());
        ObjectSceneEncoding.ObjectSlot cactusSlot = scene.slots().get(0);
        ObjectSceneEncoding.ObjectSlot aloeSlot = scene.slots().get(1);
        assertEquals(CACTUS, cactusSlot.objectId());
        assertTrue(cactusSlot.sees() && cactusSlot.smells() && cactusSlot.touches());
        assertEquals(4.0, cactusSlot.slot().distance());
        assertEquals(Math.sin(2.38), cactusSlot.slot().sine(), 1e-12);
        assertEquals(Math.cos(2.38), cactusSlot.slot().cosine(), 1e-12);
        assertTrue(cactusSlot.slot().contact());
        assertEquals(0, cactusSlot.executionRank(), "the sight entry");
        assertFalse(aloeSlot.sees() || aloeSlot.touches());
        assertTrue(aloeSlot.smells());
        assertEquals(72.1, aloeSlot.slot().distance());
        assertEquals(Math.cos(-2.48), aloeSlot.slot().cosine(), 1e-12);
        assertFalse(aloeSlot.slot().contact());
        assertEquals(3, aloeSlot.executionRank());
        assertEquals(SceneEncoding.TYPE_NAMES.indexOf("ALOE"), aloeSlot.slot().typeIndex());
    }

    @Test
    void theFeatureRowIsTheOldElevenFollowedByTheFlags() {
        ObjectSceneEncoding.ObjectSlots scene = ObjectSceneEncoding.slotsOf(designExample());
        float[] aloeRow = new float[ObjectSceneEncoding.FEATURES];
        ObjectSceneEncoding.featurise(scene.slots().get(1), aloeRow, 0);
        float[] oldRow = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(scene.slots().get(1).slot(), oldRow, 0);
        for (int feature = 0; feature < SceneEncoding.FEATURES; feature++) assertEquals(oldRow[feature], aloeRow[feature]);
        assertEquals(14, aloeRow.length);
        assertArrayEquals(new float[]{0f, 1f, 0f}, new float[]{aloeRow[11], aloeRow[12], aloeRow[13]});
        float[] cactusRow = new float[ObjectSceneEncoding.FEATURES];
        ObjectSceneEncoding.featurise(scene.slots().get(0), cactusRow, 0);
        assertArrayEquals(new float[]{1f, 1f, 1f}, new float[]{cactusRow[11], cactusRow[12], cactusRow[13]});
        assertEquals(1f, cactusRow[10], "contact");
    }

    @Test
    void aTouchOnlyObjectGetsThePlaceholderAndTheSelfEntryHasNoFlags() {
        SequentialId apple = new SequentialId(9L);
        List<Perception> candidates = List.of(new Perception(FruitType.GREEN_APPLE, apple, 0.0, 0.0, InteractionState.TOUCHING),
                new Perception(Self.get(), new SequentialId(1L), 0.0, 1.7));
        ObjectSceneEncoding.ObjectSlots scene = ObjectSceneEncoding.slotsOf(candidates);
        ObjectSceneEncoding.ObjectSlot touched = scene.slots().get(0);
        assertTrue(touched.touches() && !touched.sees() && !touched.smells());
        assertEquals(0.0, touched.slot().distance());
        assertEquals(0.0, touched.slot().sine());
        assertEquals(1.0, touched.slot().cosine(), "angle 0");
        assertTrue(touched.slot().contact());
        assertEquals(0, touched.executionRank(), "the touch entry");
        ObjectSceneEncoding.ObjectSlot self = scene.slots().get(1);
        assertEquals(SceneEncoding.SELF_TYPE, self.slot().typeIndex());
        assertFalse(self.sees() || self.smells() || self.touches());
        assertEquals(0.0, self.slot().distance());
        assertEquals(0.0, self.slot().sine());
        assertEquals(0.0, self.slot().cosine(), "self: all geometry zero, unlike the touch placeholder");
        assertFalse(self.slot().contact());
        assertEquals(1, self.executionRank());
    }

    @Test
    void geometryComesFromTheFirstSightOrSmellEntryByRankWhateverTheOrderOfSenses() {
        SequentialId apple = new SequentialId(7L);
        List<Perception> candidates = List.of(new Perception(FruitType.RED_APPLE, apple, 0.0, 0.0, InteractionState.TOUCHING),
                new Perception(FruitType.RED_APPLE, apple, 30.0, 0.4, InteractionState.SMELLING),
                new Perception(FruitType.RED_APPLE, apple, 31.0, 0.5, InteractionState.SEEING),
                new Perception(FruitType.RED_APPLE, apple, 33.0, 0.6, InteractionState.SEEING));
        ObjectSceneEncoding.ObjectSlot slot = ObjectSceneEncoding.slotsOf(candidates).slots().get(0);
        assertEquals(30.0, slot.slot().distance());
        assertEquals(Math.sin(0.4), slot.slot().sine(), 1e-12);
        assertTrue(slot.slot().contact(), "the touch entry is in contact");
        assertEquals(0, slot.firstRank());
        assertEquals(1, slot.executionRank(), "the smell entry, the first with geometry");
        assertEquals(1, ObjectSceneEncoding.executionRankOf(apple, candidates));
        assertEquals(-1, ObjectSceneEncoding.executionRankOf(new SequentialId(8L), candidates));
        assertEquals(-1, ObjectSceneEncoding.executionRankOf(null, candidates));
    }

    @Test
    void entriesWithoutAnIdOrOfAnUnknownTypeAreLeftOut() {
        List<Perception> candidates = List.of(new Perception(null, new SequentialId(3L), 10.0, 0.0, InteractionState.SEEING),
                new Perception(FruitType.RED_APPLE, null, 12.0, 0.0, InteractionState.SEEING),
                new Perception(FruitType.RED_APPLE, new SequentialId(4L), 14.0, 0.0, InteractionState.SEEING));
        ObjectSceneEncoding.ObjectSlots scene = ObjectSceneEncoding.slotsOf(candidates);
        assertEquals(1, scene.slots().size());
        assertArrayEquals(new int[]{-1, -1, 0}, scene.slotOfCandidate());
        assertEquals(2, scene.slots().get(0).executionRank());
    }

    @Test
    void moreThanTwelveObjectsAreAllKeptInFirstAppearanceOrder() {
        List<Perception> candidates = new ArrayList<>();
        for (int rank = 0; rank < 30; rank++) {
            InteractionState sense = rank % 2 == 0 ? InteractionState.SEEING : InteractionState.SMELLING;
            candidates.add(new Perception(FruitType.RED_APPLE, new SequentialId(100L + rank / 2), 10.0 + rank, 0.0, sense));
        }
        ObjectSceneEncoding.ObjectSlots scene = ObjectSceneEncoding.slotsOf(candidates);
        assertEquals(15, scene.slots().size(), "the cap of 12 is applied when a model row is written, after the target is put first");
        for (int slot = 0; slot < 15; slot++) {
            assertEquals(100L + slot, scene.slots().get(slot).objectId().key);
            assertEquals(10.0 + 2 * slot, scene.slots().get(slot).slot().distance());
        }
    }
}
