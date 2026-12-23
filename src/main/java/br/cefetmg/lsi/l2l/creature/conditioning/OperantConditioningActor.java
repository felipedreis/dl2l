package br.cefetmg.lsi.l2l.creature.conditioning;

import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Created by felipe on 23/08/17.
 */
public class OperantConditioningActor implements OperantConditioning {

    private List<ProbabilityBasedExperience> experiences;

    public OperantConditioningActor() {
        experiences = new ArrayList<>();
        for (FruitType type : FruitType.values())
            experiences.add(new ProbabilityBasedExperience(type));
        for (PlantType type : PlantType.values())
            experiences.add(new ProbabilityBasedExperience(type));
    }

    @Override
    public void varyProbability(WorldObjectType target, ActionType action, double delta, boolean valence) {
        Optional<ProbabilityBasedExperience> found = experiences.stream()
                .filter(entry -> entry.target.equals(target))
                .findAny();
        if (found.isEmpty()) return;
        ProbabilityBasedExperience experience = found.get();

        ActionProbability actionProbability = experience.actionsProbability
                .stream()
                .filter(probability -> probability.getAction().equals(action))
                .findAny()
                .orElseThrow(() -> {
                    return new IllegalArgumentException("Unknown action " + action + " for target " + target);
                });

        if(!valence)
            delta = -delta;
        double actionsDelta = -delta / (experience.actionsProbability.size() - 1d);

        actionProbability.varyProbability(delta);
        experience.actionsProbability.stream()
                .filter(ap -> ap != actionProbability)
                .forEach(ap -> ap.varyProbability(actionsDelta));
    }

    @Override
    public Optional<List<ActionProbability>> getProbabilities(WorldObjectType target) {
        return experiences.stream()
                .filter(entry -> entry.target.equals(target))
                .map(entry -> entry.actionsProbability)
                .findAny();
    }
}
