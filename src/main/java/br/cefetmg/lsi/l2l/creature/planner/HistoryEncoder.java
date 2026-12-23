package br.cefetmg.lsi.l2l.creature.planner;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import ai.djl.translate.TranslateException;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static br.cefetmg.lsi.l2l.creature.ml.SceneEncoding.DRIVES;

/** The window encoder of a split model (v6): one call for all the nodes a depth expands, whose rows share their node's vector. */
final class HistoryEncoder implements AutoCloseable {

    private final Predictor<NDList, NDList> predictor;

    HistoryEncoder(Predictor<NDList, NDList> predictor) {
        this.predictor = predictor;
    }

    EncodedHistories encode(List<Expansion> expansions) {
        Map<PlanNode, Integer> indexOfNode = new IdentityHashMap<>();
        List<SceneState> scenes = new ArrayList<>();
        for (Expansion expansion : expansions) {
            if (indexOfNode.putIfAbsent(expansion.node(), scenes.size()) == null) scenes.add(expansion.node().scene());
        }
        float[] vectors = run(scenes);
        return new EncodedHistories(indexOfNode, vectors, vectors.length / scenes.size());
    }

    private float[] run(List<SceneState> scenes) {
        int historyLength = scenes.get(0).historyLength();
        long[] pastActions = new long[scenes.size() * historyLength];
        float[] pastDriveChanges = new float[scenes.size() * historyLength * DRIVES];
        for (int node = 0; node < scenes.size(); node++) {
            System.arraycopy(scenes.get(node).pastActions, 0, pastActions, node * historyLength, historyLength);
            System.arraycopy(scenes.get(node).pastDriveChanges, 0, pastDriveChanges, node * historyLength * DRIVES, historyLength * DRIVES);
        }
        try (NDManager manager = NDManager.newBaseManager()) {
            NDList inputs = new NDList(manager.create(pastActions, new Shape(scenes.size(), historyLength)),
                    manager.create(pastDriveChanges, new Shape(scenes.size(), historyLength, DRIVES)));
            return predictor.predict(inputs).get(0).toFloatArray();
        } catch (TranslateException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Override
    public void close() {
        try {
            predictor.close();
        } catch (Exception ignored) {
            // closing a predictor that failed is not worth reporting: the planner is being discarded
        }
    }
}
