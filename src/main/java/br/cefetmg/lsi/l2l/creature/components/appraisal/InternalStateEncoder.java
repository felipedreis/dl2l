package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.components.EmotionalSystem;
import br.cefetmg.lsi.l2l.creature.ml.ModelContract;

import java.util.List;
import java.util.function.Supplier;

/**
 * Encodes the creature's internal state for the internal-state branch of the JEPA dual encoder.
 *
 * <p>Feature order is the contract's {@code internal_state_feature_order}. Three prefixes are known:
 * {@code ht_*} (homeostatic drive level), {@code nm_*} (dopamine, serotonin, orexin tonic) and
 * {@code end_*} (cortisol_tonic). Anything else is 0.
 */
public final class InternalStateEncoder {

    private static final double MIN_STD = 1e-6;

    private final ModelContract contract;
    private final Supplier<EmotionalSystem> emotions;
    private final TonicLevels tonics;

    public InternalStateEncoder(ModelContract contract, Supplier<EmotionalSystem> emotions, TonicLevels tonics) {
        this.contract = contract;
        this.emotions = emotions;
        this.tonics = tonics;
    }

    /** {@code null} when the loaded model has no dual encoder. */
    public float[] encode() {
        if (!contract.hasDualEncoder) return null;
        List<String> featureOrder = contract.internalStateFeatureOrder;
        float[] state = new float[featureOrder.size()];
        for (int i = 0; i < featureOrder.size(); i++) {
            state[i] = (float) normalise(i, rawValue(featureOrder.get(i)));
        }
        return state;
    }

    private double rawValue(String feature) {
        if (feature.startsWith("ht_")) {
            return emotions.get().getLevel(feature.substring(3));
        }
        if (feature.startsWith("nm_")) {
            return switch (feature.substring(3)) {
                case "dopamine"  -> tonics.dopamine();
                case "serotonin" -> tonics.serotonin();
                case "orexin"    -> tonics.orexin();
                default          -> 0.0;
            };
        }
        if (feature.startsWith("end_")) {
            return "cortisol_tonic".equals(feature.substring(4)) ? tonics.cortisol() : 0.0;
        }
        return 0.0;
    }

    /** Per-feature z-score, only where the contract has the statistics. */
    private double normalise(int index, double raw) {
        if (contract.hMeans == null || contract.hStds == null
                || index >= contract.hMeans.size() || index >= contract.hStds.size()) {
            return raw;
        }
        double std = contract.hStds.get(index);
        return (raw - contract.hMeans.get(index)) / (std < MIN_STD ? MIN_STD : std);
    }
}
