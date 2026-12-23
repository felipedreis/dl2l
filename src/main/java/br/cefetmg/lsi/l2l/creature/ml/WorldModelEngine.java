package br.cefetmg.lsi.l2l.creature.ml;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDArrays;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.translate.TranslateException;
import br.cefetmg.lsi.l2l.creature.common.ActionType;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Per-creature synchronous inference pipeline: encoder → per-creature adapter → predictor → critic.
 *
 * Owned by FullAppraisal and used exclusively on the creature actor thread during waking.
 * The adapter Predictor is opened from the same ZooModel that MemoryConsolidator trains
 * during sleep — training updates are visible here after the next wake-up (temporal separation
 * enforced by the sleep/wake state machine + MemoryConsolidator.abortFlag).
 *
 * Call close() in FullAppraisal.postStop() to release native Predictor handles.
 */
public class WorldModelEngine implements AutoCloseable {

    private static final Logger logger = Logger.getLogger(WorldModelEngine.class.getName());

    // Must match model_contract.json action_index_order (alphabetical).
    private static final ActionType[] ACTION_ORDER = {
            ActionType.APPROACH, ActionType.AVOID, ActionType.EAT, ActionType.ESCAPE,
            ActionType.PLAY, ActionType.SLEEP, ActionType.TOUCH, ActionType.TURN, ActionType.WANDER
    };

    // Aversive dimensions are derived from contract.liveEmotionDims at runtime, not hard-coded.

    private final Predictor<NDList, NDList> encoderPredictor;
    private final Predictor<NDList, NDList> adapterPredictor;
    private final Predictor<NDList, NDList> predictorPredictor;      // null when unified
    private final Predictor<NDList, NDList> criticPredictor;         // null when unified
    private final Predictor<NDList, NDList> internalEncoderPredictor; // null when single-encoder
    private final Predictor<NDList, NDList> unifiedPredictorPredictor; // null when not unified
    private final ModelContract contract;
    private final ModelVariantStrategy strategy;

    // OOD gating — rolling EMA of latent prediction error (prediction_error_monitor.md).
    private double latentPredErrorEma;
    private final double emaAlpha;  // 2 / (N + 1), N = 100 engrams

    public WorldModelEngine(MLServiceExtension.Impl mlExt, long creatureKey) {
        this.contract = mlExt.models().contract();

        // Validate action index order at construction — fail fast on contract mismatch.
        if (contract.actionIndexOrder == null || contract.actionIndexOrder.size() != ACTION_ORDER.length)
            throw new IllegalStateException("model_contract action_index_order missing or wrong size");
        for (int i = 0; i < ACTION_ORDER.length; i++) {
            String expected = contract.actionIndexOrder.get(i);
            if (!ACTION_ORDER[i].name().equals(expected))
                throw new IllegalStateException(
                        "Action index mismatch at " + i + ": contract says '" + expected
                        + "' but ACTION_ORDER has '" + ACTION_ORDER[i].name() + "'");
        }

        MLServiceExtension.LoadedModels models = mlExt.models();
        this.encoderPredictor           = models.encoder().newPredictor();
        this.adapterPredictor           = mlExt.getOrCreateAdapter(creatureKey).newPredictor();
        this.predictorPredictor         = models.predictor()        != null ? models.predictor().newPredictor()        : null;
        this.criticPredictor            = models.critic()           != null ? models.critic().newPredictor()           : null;
        this.internalEncoderPredictor   = models.internalEncoder()  != null ? models.internalEncoder().newPredictor()  : null;
        this.unifiedPredictorPredictor  = models.unifiedPredictor() != null ? models.unifiedPredictor().newPredictor() : null;
        this.strategy                   = ModelVariantStrategyFactory.forContract(this.contract);

        this.latentPredErrorEma = contract.baselinePredError;
        this.emaAlpha           = 2.0 / (100 + 1);
    }

    /**
     * Synchronous inference: perception → encoder → adapter → predictor(action) → critic.
     * Single-encoder path; delegates to the dual-encoder overload with null internalState
     * when no InternalEncoder is present.
     *
     * @param perceptionFeatures float[inputDim] encoded per model_contract perception_feature_order
     * @param actionType         the candidate action to score
     */
    public PredictedEmotionalState predictEmotionalCost(float[] perceptionFeatures,
                                                         ActionType actionType) {
        return predictEmotionalCost(perceptionFeatures, null, actionType);
    }

    /**
     * Synchronous inference supporting both single- and dual-encoder models.
     *
     * Single-encoder: perception → encoder → adapter → predictor(action) → critic
     * Dual-encoder:   perception → encoder → adapter → concat(adapted, z_internal)
     *                           → predictor(action) → critic
     *                 where z_internal = internalEncoder(internalState)
     *
     * Returns null on TranslateException; callers treat null as Mode-1 fallback for the cycle.
     *
     * @param perceptionFeatures float[inputDim] per model_contract perception_feature_order
     * @param internalState      float[internalStateDim] live homeostatic dims, or null for single-encoder
     * @param actionType         the candidate action to score
     */
    public PredictedEmotionalState predictEmotionalCost(float[] perceptionFeatures,
                                                         float[] internalState,
                                                         ActionType actionType) {
        try (NDManager mgr = NDManager.newBaseManager()) {
            NDArray perc    = mgr.create(perceptionFeatures);
            NDArray latent  = encoderPredictor.predict(new NDList(perc)).singletonOrThrow();
            NDArray adapted = adapterPredictor.predict(new NDList(latent)).singletonOrThrow();
            NDArray actionHot = mgr.create(encodeAction(actionType));

            float[] deltas;
            if (unifiedPredictorPredictor != null && internalEncoderPredictor != null
                    && internalState != null) {
                // unified_critic path: single call returns NDList([z_next, emotion])
                NDArray zInternal = internalEncoderPredictor.predict(
                        new NDList(mgr.create(internalState))).singletonOrThrow();
                NDList result = unifiedPredictorPredictor.predict(
                        new NDList(adapted, actionHot, zInternal));
                deltas = result.get(1).toFloatArray();  // index 1 = emotion head output
            } else {
                // legacy dual- or single-encoder path
                NDArray zInternal = (internalEncoderPredictor != null && internalState != null)
                        ? internalEncoderPredictor.predict(new NDList(mgr.create(internalState))).singletonOrThrow()
                        : null;
                NDArray predictorIn = strategy.buildPredictorInput(adapted, zInternal);
                NDArray nextLatent  = predictorPredictor.predict(
                        new NDList(predictorIn, actionHot)).singletonOrThrow();
                NDArray criticIn    = strategy.buildCriticInput(nextLatent, zInternal);
                deltas = criticPredictor.predict(
                        new NDList(criticIn, actionHot)).singletonOrThrow().toFloatArray();
            }
            return buildState(deltas);
        } catch (TranslateException exception) {
            logger.log(Level.WARNING, "WorldModelEngine: inference failed, returning null", exception);
            return null;
        }
    }

    /**
     * Aversive cost = sum of predicted levels for all live emotion dims (from contract).
     * Uses the same dims the Critic was trained on so the signal is never noise.
     * Lower is better; used by WorldModelFilter to rank candidates.
     */
    public double aversiveCost(PredictedEmotionalState predicted) {
        double cost = 0;
        for (int idx : contract.liveEmotionDims)
            cost += predicted.level(idx);
        return cost;
    }

    /**
     * True when the OOD EMA exceeds the self-disable threshold from prediction_error_monitor.md.
     * When true, WorldModelFilter returns its input unchanged (Mode-1 fallback for the cycle).
     */
    public boolean isOodSelfDisabled() {
        return latentPredErrorEma > contract.oodThresholdMultiplier * contract.baselinePredError;
    }

    @Override
    public void close() {
        closeSilently(encoderPredictor);
        closeSilently(adapterPredictor);
        closeSilently(predictorPredictor);
        closeSilently(criticPredictor);
        closeSilently(internalEncoderPredictor);
        closeSilently(unifiedPredictorPredictor);
    }

    // -----------------------------------------------------------------------

    private float[] encodeAction(ActionType action) {
        float[] hot = new float[contract.actionDim];
        for (int i = 0; i < ACTION_ORDER.length; i++) {
            if (ACTION_ORDER[i] == action) {
                hot[i] = 1f;
                break;
            }
        }
        return hot;
    }

    private PredictedEmotionalState buildState(float[] deltas) {
        double[] levels = new double[contract.emotionDim];
        double range = contract.maxArousal - contract.minArousal;
        for (int i = 0; i < contract.emotionDim && i < deltas.length; i++) {
            // Critic output is in [-1, 1] (tanh-bounded during training).
            // Map linearly to [minArousal, maxArousal].
            double normalised = (deltas[i] + 1.0) / 2.0;
            double level = contract.minArousal + normalised * range;
            levels[i] = Math.max(contract.minArousal, Math.min(contract.maxArousal, level));
        }
        return new PredictedEmotionalState(levels);
    }

    private static void closeSilently(AutoCloseable closeable) {
        if (closeable != null) try { closeable.close(); } catch (Exception ignored) {}
    }
}
