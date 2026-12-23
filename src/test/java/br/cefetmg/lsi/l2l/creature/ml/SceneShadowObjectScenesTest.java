package br.cefetmg.lsi.l2l.creature.ml;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.ScenePredictionState;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.Self;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real logged decision cycles of a6_collect2 (validation trial 7, all densities; analysis/diagnostics/a6_java_parity_fixture_objects.py) go
 * through the Java one-slot-per-object scene ({@link ObjectSceneEncoding}) and the TorchScript v5/v6 modules, and must give what the Python
 * pipeline (ml/scene/data_objects.py and the seed-0 checkpoints) gives: the same feature rows (target first) and, for the act the creature
 * took on the entry it used, the same outputs for the target and the drives within 2e-3. The rows include objects reported by several
 * senses, touch entries, the self entry, scenes with more than 8 and more than 12 objects, and cycles at the start of life.
 */
class SceneShadowObjectScenesTest {

    private static final double OUTPUT_TOLERANCE = 2e-3;
    private static final double FEATURE_TOLERANCE = 1e-5;
    private static final List<String> MODELS = List.of("v5", "v6");

    private static WorldObjectType type(String name) {
        return switch (name) {
            case "self" -> Self.get();
            case "CACTUS" -> PlantType.CACTUS;
            case "ALOE" -> PlantType.ALOE;
            default -> FruitType.valueOf(name);
        };
    }

    private static List<Perception> perceptionsOf(JsonNode row) {
        List<Perception> scene = new ArrayList<>();
        for (JsonNode entry : row.get("perceptions")) {
            assertEquals(scene.size(), entry.get("rank").asInt(), "entries in rank order");
            InteractionState sense = entry.get("sense").isNull() ? null : InteractionState.valueOf(entry.get("sense").asText());
            scene.add(new Perception(type(entry.get("type").asText()), new SequentialId(entry.get("key").asLong()),
                    entry.get("distance").asDouble(), entry.get("angle").asDouble(), sense));
        }
        return scene;
    }

    /** The Java feature rows of the row's scene: the target object first, then the others in order, at most 12. */
    private static List<float[]> javaFeatures(List<Perception> scene, int targetRank) {
        ObjectSceneEncoding.ObjectSlots slots = ObjectSceneEncoding.slotsOf(scene);
        int targetSlot = slots.slotOfCandidate()[targetRank];
        List<Integer> order = new ArrayList<>(List.of(targetSlot));
        for (int slot = 0; slot < slots.slots().size() && order.size() < SceneEncoding.MAX_SLOTS; slot++) if (slot != targetSlot) order.add(slot);
        List<float[]> rows = new ArrayList<>();
        for (int slot : order) {
            float[] features = new float[ObjectSceneEncoding.FEATURES];
            ObjectSceneEncoding.featurise(slots.slots().get(slot), features, 0);
            rows.add(features);
        }
        return rows;
    }

    private static String featureMismatch(JsonNode row, List<Perception> scene) {
        List<float[]> java = javaFeatures(scene, row.get("target_rank").asInt());
        JsonNode python = row.get("features");
        if (java.size() != python.size()) return "slots: python " + python.size() + " java " + java.size();
        for (int slot = 0; slot < java.size(); slot++) {
            for (int feature = 0; feature < ObjectSceneEncoding.FEATURES; feature++) {
                double want = python.get(slot).get(feature).asDouble();
                if (Math.abs(want - java.get(slot)[feature]) > FEATURE_TOLERANCE) {
                    return "slot " + slot + " feature " + feature + ": python " + want + " java " + java.get(slot)[feature];
                }
            }
        }
        return null;
    }

    private static void recordHistory(SceneShadow shadow, JsonNode row) {
        List<JsonNode> history = new ArrayList<>();
        row.get("history").forEach(history::add);
        history.sort(Comparator.comparingLong(node -> node.get("cycle").asLong()));
        for (JsonNode step : history) {
            double[] levels = new double[4];
            for (int drive = 0; drive < 4; drive++) levels[drive] = step.get("h").get(drive).asDouble();
            shadow.record(step.get("cycle").asLong(), ActionType.valueOf(step.get("action").asText()), levels);
        }
    }

    private static String outputMismatch(JsonNode row, List<ScenePredictionState> predictions, String model) {
        int rank = row.get("target_rank").asInt();
        ScenePredictionState prediction = predictions.stream()
                .filter(candidate -> candidate.getModel().equals(model) && candidate.getTargetRank() == rank).findFirst().orElse(null);
        if (prediction == null) return model + " no row for rank " + rank;
        JsonNode node = row.get("expected").get(model);
        double[] want = {node.get("p_present").asDouble(), node.get("d_dist").asDouble(), node.get("d_sin").asDouble(),
                node.get("d_cos").asDouble(), node.get("p_contact").asDouble(), node.get("dh").get(0).asDouble(),
                node.get("dh").get(1).asDouble(), node.get("dh").get(2).asDouble(), node.get("dh").get(3).asDouble()};
        for (int output = 0; output < want.length; output++) {
            if (Math.abs(want[output] - prediction.getV(output)) > OUTPUT_TOLERANCE * Math.max(1.0, Math.abs(want[output]))) {
                return model + " output " + output + ": python " + want[output] + " java " + prediction.getV(output);
            }
        }
        return null;
    }

    @Test
    void javaBuildsTheSameObjectScenesAndPredictsTheSameAsPython() throws Exception {
        JsonNode rows;
        try (InputStream in = getClass().getResourceAsStream("/models/scene/real_scenes_objects.json")) {
            rows = new ObjectMapper().readTree(in);
        }
        ActorSystem system = ActorSystem.create("object-scenes", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        List<String> bad = new ArrayList<>();
        try {
            SceneModelExtension.Impl extension = SceneModelExtension.of(system);
            for (JsonNode row : rows) {
                String where = row.get("density").asText() + " creature " + row.get("creature") + " cycle " + row.get("cycle")
                        + " (" + row.get("case").asText() + "): ";
                List<Perception> scene = perceptionsOf(row);
                String featureProblem = featureMismatch(row, scene);
                if (featureProblem != null) bad.add(where + featureProblem);
                double[] levels = new double[4];
                for (int drive = 0; drive < 4; drive++) levels[drive] = row.get("h").get(drive).asDouble();
                ActionType act = ActionType.valueOf(row.get("action").asText());
                try (SceneShadow shadow = new SceneShadow(extension, row.get("creature").asLong(), MODELS)) {
                    recordHistory(shadow, row);
                    List<ScenePredictionState> predictions = shadow.predict(row.get("cycle").asLong(), scene, levels, perception -> List.of(act));
                    for (String model : MODELS) {
                        String outputProblem = outputMismatch(row, predictions, model);
                        if (outputProblem != null) bad.add(where + outputProblem);
                    }
                }
            }
        } finally {
            system.terminate();
        }
        assertTrue(rows.size() >= 90, "about 100 real rows");
        assertTrue(bad.isEmpty(), bad.size() + " mismatches in " + rows.size() + " rows: " + bad.subList(0, Math.min(5, bad.size())));
    }
}
