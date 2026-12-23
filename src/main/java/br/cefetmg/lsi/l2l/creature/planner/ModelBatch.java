package br.cefetmg.lsi.l2l.creature.planner;

import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import br.cefetmg.lsi.l2l.creature.ml.SceneEncoding;

import java.util.Arrays;
import java.util.List;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;
import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.MAX_SLOTS;

/**
 * The scene model's inputs for a batch of expansions, as flat arrays in the model's layout (ml/scene/model.py; for v5/v6 with the
 * sense flags of ml/scene/model_objects.py): per row the scene
 * with the target slot first and the other objects still present after it, a mask, the target marker, the act, the drives, and the
 * history (the window itself, or for a split model its encoded vector). {@link #slotOrder} remembers which slot went to which position, so the outputs can be written back to the right slot.
 */
final class ModelBatch {

    final int size;
    final int historyLength;
    /** Numbers per slot: 11 for v3/v4, 14 for v5/v6 (the sense flags). */
    final int featureCount;
    final float[] features;
    final float[] mask;
    final float[] isTarget;
    final float[] driveLevels;
    final long[] actions;
    final long[] pastActions;
    final float[] pastDriveChanges;
    /** The histories already encoded (split models), in place of the two history inputs above; null otherwise. */
    private final EncodedHistories encoded;
    private final float[] historyVectors;
    /** {@code slotOrder[batchRow][position]}: the slot at that position of the row's scene (position 0 is the target). */
    final int[][] slotOrder;

    private ModelBatch(int size, int historyLength, int featureCount, EncodedHistories encoded) {
        this.size = size;
        this.historyLength = historyLength;
        this.featureCount = featureCount;
        this.features = new float[size * MAX_SLOTS * featureCount];
        this.mask = new float[size * MAX_SLOTS];
        this.isTarget = new float[size * MAX_SLOTS];
        this.driveLevels = new float[size * DRIVES];
        this.actions = new long[size];
        this.pastActions = new long[size * historyLength];
        this.pastDriveChanges = new float[size * historyLength * DRIVES];
        this.encoded = encoded;
        this.historyVectors = encoded == null ? null : new float[size * encoded.width()];
        this.slotOrder = new int[size][];
    }

    /** The inputs for {@code expansions} (all of the same plan), one row each, in order. */
    static ModelBatch of(List<Expansion> expansions, int historyLength, EncodedHistories encoded) {
        int featureCount = expansions.get(0).node().scene().objects.featureCount();
        ModelBatch batch = new ModelBatch(expansions.size(), historyLength, featureCount, encoded);
        for (int batchRow = 0; batchRow < batch.size; batchRow++) {
            batch.writeRow(batchRow, expansions.get(batchRow));
        }
        return batch;
    }

    private void writeRow(int batchRow, Expansion expansion) {
        SceneState scene = expansion.node().scene();
        slotOrder[batchRow] = targetFirstOrder(scene, expansion.slot());
        writeSlots(batchRow, scene);
        isTarget[batchRow * MAX_SLOTS] = 1f;
        actions[batchRow] = expansion.actionIndex();
        for (int drive = 0; drive < DRIVES; drive++) driveLevels[batchRow * DRIVES + drive] = (float) scene.driveLevels[drive];
        writeHistory(batchRow, expansion);
    }

    private void writeHistory(int batchRow, Expansion expansion) {
        if (encoded != null) {
            encoded.copyTo(expansion.node(), historyVectors, batchRow);
            return;
        }
        SceneState scene = expansion.node().scene();
        System.arraycopy(scene.pastActions, 0, pastActions, batchRow * historyLength, historyLength);
        System.arraycopy(scene.pastDriveChanges, 0, pastDriveChanges, batchRow * historyLength * DRIVES, historyLength * DRIVES);
    }

    /** The target slot, then every other slot whose object is still present, in slot order, up to the model's slot count. */
    static int[] targetFirstOrder(SceneState scene, int targetSlot) {
        int[] order = new int[MAX_SLOTS];
        int filled = 0;
        order[filled++] = targetSlot;
        for (int slot = 0; slot < scene.objects.count() && filled < MAX_SLOTS; slot++) {
            if (slot != targetSlot && scene.present[slot]) order[filled++] = slot;
        }
        return Arrays.copyOf(order, filled);
    }

    private void writeSlots(int batchRow, SceneState scene) {
        int[] order = slotOrder[batchRow];
        for (int position = 0; position < order.length; position++) {
            int slot = order[position];
            scene.objects.featurise(slot, new SceneEncoding.Slot(scene.objects.typeIndex()[slot], scene.distance[slot], scene.sine[slot],
                    scene.cosine[slot], scene.contact[slot]), features, (batchRow * MAX_SLOTS + position) * featureCount);
            mask[batchRow * MAX_SLOTS + position] = 1f;
        }
    }

    /**
     * The batch as the model's input tensors: seven, or six when the histories are already encoded; {@code windowed} (v4, v6) gives
     * the history a time axis.
     */
    NDList toTensors(NDManager manager, boolean windowed) {
        NDList tensors = new NDList(manager.create(features, new Shape(size, MAX_SLOTS, featureCount)), manager.create(mask, new Shape(size, MAX_SLOTS)),
                manager.create(isTarget, new Shape(size, MAX_SLOTS)), manager.create(actions),
                manager.create(driveLevels, new Shape(size, DRIVES)));
        if (encoded != null) {
            tensors.add(manager.create(historyVectors, new Shape(size, encoded.width())));
        } else {
            addHistoryWindow(tensors, manager, windowed);
        }
        return tensors;
    }

    private void addHistoryWindow(NDList tensors, NDManager manager, boolean windowed) {
        NDArray pastActionTensor = windowed ? manager.create(pastActions, new Shape(size, historyLength))
                : manager.create(pastActions, new Shape(size));
        NDArray pastDriveTensor = windowed ? manager.create(pastDriveChanges, new Shape(size, historyLength, DRIVES))
                : manager.create(pastDriveChanges, new Shape(size, DRIVES));
        tensors.add(pastActionTensor);
        tensors.add(pastDriveTensor);
    }
}
