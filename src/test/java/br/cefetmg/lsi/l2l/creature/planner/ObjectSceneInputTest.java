package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.ObjectSceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;
import br.cefetmg.lsi.l2l.creature.ml.SceneHistory;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The planner's scene and model inputs for v5/v6 (one slot per object, sense flags), without a model. */
class ObjectSceneInputTest {

    private static final SequentialId CACTUS = new SequentialId(273L);
    private static final SequentialId ALOE = new SequentialId(565L);
    private static final double[] LEVELS = {1.0, 0.5, 0.0, 0.3};

    private static List<Perception> designExample() {
        return List.of(new Perception(PlantType.CACTUS, CACTUS, 4.0, 2.38, InteractionState.SEEING),
                new Perception(PlantType.CACTUS, CACTUS, 4.0, 2.38, InteractionState.SMELLING),
                new Perception(PlantType.CACTUS, CACTUS, 0.0, 0.0, InteractionState.TOUCHING),
                new Perception(PlantType.ALOE, ALOE, 72.1, -2.48, InteractionState.SMELLING));
    }

    private static float[] row(ModelBatch batch, int batchRow, int position) {
        float[] values = new float[batch.featureCount];
        System.arraycopy(batch.features, (batchRow * SceneEncoding.MAX_SLOTS + position) * batch.featureCount, values, 0, batch.featureCount);
        return values;
    }

    @Test
    void theFirstSceneHasOneSlotPerObjectWithItsExecutionEntry() {
        SceneState scene = SceneState.observed(designExample(), LEVELS, 10, new SceneHistory(), 1, true);
        assertEquals(2, scene.objects.count());
        assertTrue(scene.objects.objectSlots());
        assertArrayEquals(new int[]{0, 3}, new int[]{scene.objects.candidateRank()[0], scene.objects.candidateRank()[1]});
        assertArrayEquals(new boolean[]{true, true, true}, scene.objects.senses()[0]);
        assertArrayEquals(new boolean[]{false, true, false}, scene.objects.senses()[1]);
        assertTrue(scene.contact[0]);
        assertEquals(72.1, scene.distance[1]);
    }

    @Test
    void aModelRowPutsTheTargetFirstWithItsFlags() {
        SceneState scene = SceneState.observed(designExample(), LEVELS, 10, new SceneHistory(), 1, true);
        PlanNode start = PlanNode.start(scene);
        int approach = SceneEncoding.actionIndex(ActionType.APPROACH);
        ModelBatch batch = ModelBatch.of(List.of(new Expansion(start, 1, approach, 0)), 1, null);
        assertEquals(ObjectSceneEncoding.FEATURES, batch.featureCount);
        assertEquals(batch.size * SceneEncoding.MAX_SLOTS * 14, batch.features.length);
        float[] expectedAloe = new float[14];
        ObjectSceneEncoding.featurise(ObjectSceneEncoding.slotsOf(designExample()).slots().get(1), expectedAloe, 0);
        float[] expectedCactus = new float[14];
        ObjectSceneEncoding.featurise(ObjectSceneEncoding.slotsOf(designExample()).slots().get(0), expectedCactus, 0);
        assertArrayEquals(expectedAloe, row(batch, 0, 0), "the target (aloe) first");
        assertArrayEquals(expectedCactus, row(batch, 0, 1));
        assertArrayEquals(new float[14], row(batch, 0, 2), "padding");
        assertEquals(1f, batch.isTarget[0]);
        assertArrayEquals(new float[]{1f, 1f, 0f}, new float[]{batch.mask[0], batch.mask[1], batch.mask[2]});
    }

    @Test
    void theOldScenesKeepElevenFeaturesAndNoFlags() {
        SceneState scene = SceneState.observed(designExample(), LEVELS, 10, new SceneHistory(), 1);
        assertFalse(scene.objects.objectSlots());
        assertEquals(SceneEncoding.FEATURES, ModelBatch.of(List.of(new Expansion(PlanNode.start(scene), 0, 0, 0)), 1, null).featureCount);
        assertEquals(0, scene.objects.candidateRank()[0], "first entry kept");
    }

    @Test
    void aKeptStepIsFoundOnTheExecutionEntry() {
        List<Perception> touchFirst = List.of(new Perception(PlantType.CACTUS, CACTUS, 0.0, 0.0, InteractionState.TOUCHING),
                new Perception(PlantType.CACTUS, CACTUS, 4.0, 2.38, InteractionState.SEEING));
        assertEquals(1, PlanValidity.rankOf(CACTUS, touchFirst, true));
        assertEquals(0, PlanValidity.rankOf(CACTUS, touchFirst, false));
        assertEquals(-1, PlanValidity.rankOf(ALOE, touchFirst, true));
    }

    @Test
    void thePlannerSceneKeepsAtMostTwelveObjects() {
        List<Perception> many = new ArrayList<>();
        for (int object = 0; object < 15; object++) {
            many.add(new Perception(FruitType.RED_APPLE, new SequentialId(100L + object), 20.0 + object, 0.0, InteractionState.SEEING));
            many.add(new Perception(FruitType.RED_APPLE, new SequentialId(100L + object), 20.0 + object, 0.0, InteractionState.SMELLING));
        }
        SceneState scene = SceneState.observed(many, LEVELS, 10, new SceneHistory(), 1, true);
        assertEquals(SceneEncoding.MAX_SLOTS, scene.objects.count());
        assertEquals(22, scene.objects.candidateRank()[11]);
    }
}
