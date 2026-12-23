package br.cefetmg.lsi.l2l.creature.planner;

import java.util.Map;

/**
 * The history vectors of one depth of the search, encoded once per expanded node.
 *
 * @param indexOfNode each expanded node's index (an identity map: nodes are compared as objects, not by content)
 * @param vectors     the vectors, {@link #width} numbers per node, in index order
 * @param width       numbers per vector
 */
record EncodedHistories(Map<PlanNode, Integer> indexOfNode, float[] vectors, int width) {

    /** Copies the history vector of {@code node} to row {@code batchRow} of {@code rows}. */
    void copyTo(PlanNode node, float[] rows, int batchRow) {
        System.arraycopy(vectors, indexOfNode.get(node) * width, rows, batchRow * width, width);
    }
}
