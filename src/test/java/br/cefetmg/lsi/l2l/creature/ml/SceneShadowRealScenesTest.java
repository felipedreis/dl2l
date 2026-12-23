package br.cefetmg.lsi.l2l.creature.ml;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.ScenePredictionState;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real logged decision cycles (a6_collect, trial 7; analysis/diagnostics/a6_java_parity_fixture.py) go through the Java scene building and the
 * TorchScript models, and must give what the Python pipeline (ml/scene/data.py and the checkpoint) gives for the act the creature took.
 * The logged candidate sets contain the same object more than once (touch and sight); the Python training data keeps the first of them.
 */
class SceneShadowRealScenesTest {

    private static WorldObjectType type(String name) {
        return switch (name) {
            case "self" -> Self.get();
            case "CACTUS" -> PlantType.CACTUS;
            case "ALOE" -> PlantType.ALOE;
            default -> FruitType.valueOf(name);
        };
    }

    /** For running inside the container image (the native libtorch there is a different build from the Mac's): prints the result and exits non-zero on a mismatch. */
    public static void main(String[] args) throws Exception {
        try { new SceneShadowRealScenesTest().javaBuildsTheSameScenesAndPredictsTheSameAsPython(); System.out.println("REAL-SCENE PARITY: OK"); System.exit(0); }
        catch (AssertionError error) { System.out.println("REAL-SCENE PARITY: FAILED " + error.getMessage().substring(0, Math.min(400, error.getMessage().length()))); System.exit(1); }
    }

    @Test
    void javaBuildsTheSameScenesAndPredictsTheSameAsPython() throws Exception {
        JsonNode rows;
        try (InputStream in = getClass().getResourceAsStream("/models/scene/real_scenes.json")) {
            rows = new ObjectMapper().readTree(in);
        }
        ActorSystem system = ActorSystem.create("real-scenes", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        SceneModelExtension.Impl ext = SceneModelExtension.of(system);
        List<String> bad = new ArrayList<>();
        int checked = 0, dupRows = 0, dupBad = 0;
        for (JsonNode row : rows) {
            boolean dup = row.get("has_duplicate").asBoolean();
            List<Perception> scene = new ArrayList<>();
            for (JsonNode p : row.get("perceptions")) {
                scene.add(new Perception(type(p.get("type").asText()), new SequentialId(p.get("key").asLong()), p.get("distance").asDouble(), p.get("angle").asDouble()));
            }
            double[] driveLevels = new double[4];
            for (int i = 0; i < 4; i++) driveLevels[i] = row.get("h").get(i).asDouble();
            long cycle = row.get("cycle").asLong();
            ActionType act = ActionType.valueOf(row.get("action").asText());
            try (SceneShadow shadow = new SceneShadow(ext, row.get("creature").asLong(), List.of("v3", "v4"))) {
                List<JsonNode> hist = new ArrayList<>();
                row.get("history").forEach(hist::add);
                hist.sort(Comparator.comparingLong(node -> node.get("cycle").asLong()));
                for (JsonNode e : hist) {
                    double[] hh = new double[4];
                    for (int i = 0; i < 4; i++) hh[i] = e.get("h").get(i).asDouble();
                    shadow.record(e.get("cycle").asLong(), ActionType.valueOf(e.get("action").asText()), hh);
                }
                List<ScenePredictionState> out = shadow.predict(cycle, scene, driveLevels, perception -> List.of(act));
                int rank = row.get("target_rank").asInt();
                checked++;
                if (dup) dupRows++;
                boolean rowBad = false;
                for (String model : List.of("v3", "v4")) {
                    ScenePredictionState predictionState = out.stream().filter(candidate -> candidate.getModel().equals(model) && candidate.getTargetRank() == rank).findFirst().orElse(null);
                    if (predictionState == null) { bad.add(row.get("cycle") + " " + model + " no row for rank " + rank); rowBad = true; continue; }
                    JsonNode node = row.get("expected").get(model);
                    double[] want = {node.get("p_present").asDouble(), node.get("d_dist").asDouble(), node.get("d_sin").asDouble(), node.get("d_cos").asDouble(), node.get("p_contact").asDouble(),
                            node.get("dh").get(0).asDouble(), node.get("dh").get(1).asDouble(), node.get("dh").get(2).asDouble(), node.get("dh").get(3).asDouble()};
                    for (int k = 0; k < want.length; k++) {
                        if (Math.abs(want[k] - predictionState.getV(k)) > 2e-3 * Math.max(1.0, Math.abs(want[k]))) {
                            bad.add("cycle " + row.get("cycle") + " " + model + " output " + k + ": python " + want[k] + " java " + predictionState.getV(k) + (dup ? " (duplicated object)" : ""));
                            rowBad = true;
                            break;
                        }
                    }
                }
                if (rowBad && dup) dupBad++;
            }
        }
        system.terminate();
        assertTrue(bad.isEmpty(), bad.size() + " of " + checked + " rows differ (" + dupBad + " of the " + dupRows + " rows with a duplicated object): " + bad.subList(0, Math.min(5, bad.size())));
    }
}
