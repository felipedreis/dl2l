package br.cefetmg.lsi.l2l.creature.bd;

import java.util.UUID;

/**
 * Scene model in shadow mode (docs/plans/a6-scene-model-in-creature.md): what a scene model predicted, for one candidate
 * (action, target) of a decision cycle, from the scene and drives the creature saw. The arbiter's choice is not affected.
 * {@code targetRank} is the target's rank in that cycle's {@code decision_percepts}. Predictions are for the target's slot:
 * the chance it is still a candidate next cycle, the change of its distance (units), sin and cos, the chance it is in contact,
 * and the change of the four drives. Rows are immutable.
 */
public class ScenePredictionState implements PersistenceState {

    private final UUID id = UUID.randomUUID();
    private final long creatureKey;
    private final long cycle;
    private final String model;
    private final String action;
    private final int targetRank;
    private final double[] prediction; // pPresent, dDist, dSin, dCos, pContact, dHunger, dSleep, dPain, dTedium

    public ScenePredictionState(long creatureKey, long cycle, String model, String action, int targetRank, double[] prediction) {
        this.creatureKey = creatureKey;
        this.cycle = cycle;
        this.model = model;
        this.action = action;
        this.targetRank = targetRank;
        this.prediction = prediction.clone();
    }

    public UUID getId() { return id; }
    public long getCreatureKey() { return creatureKey; }
    public long getCycle() { return cycle; }
    public String getModel() { return model; }
    public String getAction() { return action; }
    public int getTargetRank() { return targetRank; }
    public double getV(int index) { return prediction[index]; }
}
