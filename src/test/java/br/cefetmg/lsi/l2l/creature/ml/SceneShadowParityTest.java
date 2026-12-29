package br.cefetmg.lsi.l2l.creature.ml;

import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import akka.actor.ActorSystem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The TorchScript scene models give in Java what they gave in Python (fixtures written by ml/scene/export.py), and the slot features match ml/scene/model.py. */
class SceneShadowParityTest {

    private static ActorSystem system;

    @BeforeAll
    static void up() { system = ActorSystem.create("scene-parity", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local")); }

    @AfterAll
    static void down() { system.terminate(); }

    private static void flat(JsonNode node, List<Double> out) {
        if (node.isArray()) node.forEach(child -> flat(child, out)); else out.add(node.asDouble());
    }

    private static float[] floats(JsonNode node) {
        List<Double> values = new ArrayList<>();
        flat(node, values);
        float[] result = new float[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = values.get(i).floatValue();
        return result;
    }

    private static long[] longs(JsonNode node) {
        List<Double> values = new ArrayList<>();
        flat(node, values);
        long[] result = new long[values.size()];
        for (int i = 0; i < result.length; i++) result[i] = Math.round(values.get(i));
        return result;
    }

    private static Shape shape(JsonNode node) {
        List<Long> dims = new ArrayList<>();
        for (JsonNode c = node; c.isArray(); c = c.get(0)) dims.add((long) c.size());
        return new Shape(dims.stream().mapToLong(Long::longValue).toArray());
    }

    private void check(String name) throws Exception {
        JsonNode fx;
        try (InputStream in = getClass().getResourceAsStream("/models/scene/" + name + "/parity_fixture.json")) {
            fx = new ObjectMapper().readTree(in);
        }
        compare(name, fx);
    }

    /** For running a large batch (the planner sends about 400 rows per call) inside the container image: java ... SceneShadowParityTest bigBatch <name> <fixture.json>. */
    public static void main(String[] args) throws Exception {
        system = ActorSystem.create("big", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        JsonNode fx = new ObjectMapper().readTree(new java.io.File(args[1]));
        try { new SceneShadowParityTest().compare(args[0], fx); System.out.println("BIG PARITY " + args[0] + ": OK"); System.exit(0); }
        catch (AssertionError error) { System.out.println("BIG PARITY " + args[0] + ": FAILED " + error.getMessage()); System.exit(1); }
    }

    private void compare(String name, JsonNode fx) throws Exception {
        JsonNode in = fx.get("inputs"), out = fx.get("outputs");
        try (NDManager mgr = NDManager.newBaseManager();
             Predictor<NDList, NDList> predictor = SceneModelExtension.of(system).model(name).newPredictor()) {
            NDList inputs = new NDList(
                    mgr.create(floats(in.get("feat")), shape(in.get("feat"))), mgr.create(floats(in.get("mask")), shape(in.get("mask"))),
                    mgr.create(floats(in.get("is_target")), shape(in.get("is_target"))), mgr.create(longs(in.get("action"))),
                    mgr.create(floats(in.get("h")), shape(in.get("h"))), mgr.create(longs(in.get("prev_action")), shape(in.get("prev_action"))),
                    mgr.create(floats(in.get("prev_dh")), shape(in.get("prev_dh"))));
            NDList got = predictor.predict(inputs);
            String[] names = {"geo", "contact", "present", "dh"};
            for (int i = 0; i < 4; i++) {
                float[] want = floats(out.get(names[i])), have = got.get(i).toFloatArray();
                assertEquals(want.length, have.length, name + " " + names[i]);
                for (int k = 0; k < want.length; k++) assertEquals(want[k], have[k], 1e-4, name + " " + names[i] + "[" + k + "]");
            }
        }
    }

    @Test
    void v3GivesInJavaWhatItGaveInPython() throws Exception { check("v3"); }

    @Test
    void v4GivesInJavaWhatItGaveInPython() throws Exception { check("v4"); }

    /** v5/v6: 14 numbers per slot (fixtures written by ml/scene/export_objects.py from seed 0). */
    @Test
    void v5GivesInJavaWhatItGaveInPython() throws Exception { check("v5"); }

    @Test
    void v6GivesInJavaWhatItGaveInPython() throws Exception { check("v6"); }

    @Test
    void v7GivesInJavaWhatItGaveInPython() throws Exception { check("v7"); }

    @Test
    void slotFeaturesMatchThePythonFeaturise() {
        // python: featurise(typ=CACTUS(3), dist=200, sin=sin(0.5), cos=cos(0.5), contact=False) -> onehot, near 1.0, far 0.05, sin, cos, 0
        float[] cactusFeatures = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(new SceneEncoding.Slot(3, 200.0, Math.sin(0.5), Math.cos(0.5), false), cactusFeatures, 0);
        assertEquals(1f, cactusFeatures[3]);
        assertEquals(1f, cactusFeatures[6], 1e-6);
        assertEquals(0.05f, cactusFeatures[7], 1e-6);
        assertEquals((float) Math.sin(0.5), cactusFeatures[8], 1e-6);
        assertEquals((float) Math.cos(0.5), cactusFeatures[9], 1e-6);
        assertEquals(0f, cactusFeatures[10]);
        float[] selfFeatures = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(new SceneEncoding.Slot(5, 0.0, 0.0, 0.0, false), selfFeatures, 0); // self
        assertEquals(1f, selfFeatures[5]);
        assertEquals(0f, selfFeatures[6]);
        float[] contactFeatures = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(new SceneEncoding.Slot(0, 12.0, 0.0, 1.0, true), contactFeatures, 0);
        assertEquals(0.08f, contactFeatures[6], 1e-6);
        assertEquals(1f, contactFeatures[10]);
    }
}
