package br.cefetmg.lsi.l2l.creature.planner;

import ai.djl.ndarray.NDList;

/**
 * The scene model's outputs for a batch, flattened in the batch's layout: per row and slot position the change of distance (in units
 * of vision), of sine and of cosine, the contact logit and the presence logit; per row the change of each drive.
 */
record ModelOutputs(float[] geometry, float[] contactLogit, float[] presenceLogit, float[] driveChange) {

    static ModelOutputs of(NDList outputs) {
        return new ModelOutputs(outputs.get(0).toFloatArray(), outputs.get(1).toFloatArray(), outputs.get(2).toFloatArray(),
                outputs.get(3).toFloatArray());
    }
}
