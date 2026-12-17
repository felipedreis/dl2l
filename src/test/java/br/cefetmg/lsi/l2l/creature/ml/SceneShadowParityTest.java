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

    private static void flat(JsonNode n, List<Double> out) {
        if (n.isArray()) n.forEach(c -> flat(c, out)); else out.add(n.asDouble());
    }

    private static float[] floats(JsonNode n) {
        List<Double> l = new ArrayList<>();
        flat(n, l);
        float[] r = new float[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = l.get(i).floatValue();
        return r;
    }

    private static long[] longs(JsonNode n) {
        List<Double> l = new ArrayList<>();
        flat(n, l);
        long[] r = new long[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = Math.round(l.get(i));
        return r;
    }

    private static Shape shape(JsonNode n) {
        List<Long> dims = new ArrayList<>();
        for (JsonNode c = n; c.isArray(); c = c.get(0)) dims.add((long) c.size());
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
        catch (AssertionError e) { System.out.println("BIG PARITY " + args[0] + ": FAILED " + e.getMessage()); System.exit(1); }
    }

    private void compare(String name, JsonNode fx) throws Exception {
        JsonNode in = fx.get("inputs"), out = fx.get("outputs");
        try (NDManager mgr = NDManager.newBaseManager();
             Predictor<NDList, NDList> p = SceneModelExtension.of(system).model(name).newPredictor()) {
            NDList inputs = new NDList(
                    mgr.create(floats(in.get("feat")), shape(in.get("feat"))), mgr.create(floats(in.get("mask")), shape(in.get("mask"))),
                    mgr.create(floats(in.get("is_target")), shape(in.get("is_target"))), mgr.create(longs(in.get("action"))),
                    mgr.create(floats(in.get("h")), shape(in.get("h"))), mgr.create(longs(in.get("prev_action")), shape(in.get("prev_action"))),
                    mgr.create(floats(in.get("prev_dh")), shape(in.get("prev_dh"))));
            NDList got = p.predict(inputs);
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

    @Test
    void slotFeaturesMatchThePythonFeaturise() {
        // python: featurise(typ=CACTUS(3), dist=200, sin=sin(0.5), cos=cos(0.5), contact=False) -> onehot, near 1.0, far 0.05, sin, cos, 0
        float[] f = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(new SceneEncoding.Slot(3, 200.0, Math.sin(0.5), Math.cos(0.5), false), f, 0);
        assertEquals(1f, f[3]);
        assertEquals(1f, f[6], 1e-6);
        assertEquals(0.05f, f[7], 1e-6);
        assertEquals((float) Math.sin(0.5), f[8], 1e-6);
        assertEquals((float) Math.cos(0.5), f[9], 1e-6);
        assertEquals(0f, f[10]);
        float[] g = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(new SceneEncoding.Slot(5, 0.0, 0.0, 0.0, false), g, 0); // self
        assertEquals(1f, g[5]);
        assertEquals(0f, g[6]);
        float[] c = new float[SceneEncoding.FEATURES];
        SceneEncoding.featurise(new SceneEncoding.Slot(0, 12.0, 0.0, 1.0, true), c, 0);
        assertEquals(0.08f, c[6], 1e-6);
        assertEquals(1f, c[10]);
    }
}
