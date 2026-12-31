package br.cefetmg.lsi.l2l.creature.ml;

import ai.djl.MalformedModelException;
import ai.djl.repository.zoo.Criteria;
import ai.djl.repository.zoo.ModelNotFoundException;
import ai.djl.repository.zoo.ZooModel;
import ai.djl.ndarray.NDList;
import ai.djl.translate.NoopTranslator;
import akka.actor.AbstractExtensionId;
import akka.actor.ActorSystem;
import akka.actor.ExtendedActorSystem;
import akka.actor.Extension;
import akka.actor.ExtensionIdProvider;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Per-JVM holder of the scene world models (ml/scene, docs/plans/a6-scene-model-in-creature.md): one TorchScript module per
 * name ({@link SceneModels#NAMES}: v3, v4, v5, v6), loaded from {@code /models/scene/<name>/scene_model.pt} on first use. Creatures open their own Predictor on it.
 * The planner loads {@link #plannerModules}: for v6 two cheaper files with the same outputs (ml/scene/export_planner.py).
 */
public class SceneModelExtension extends AbstractExtensionId<SceneModelExtension.Impl> implements ExtensionIdProvider {

    public static final SceneModelExtension Id = new SceneModelExtension();

    @Override
    public SceneModelExtension lookup() {
        return Id;
    }

    public static Impl of(ActorSystem system) {
        return system.registerExtension(Id);
    }

    @Override
    public Impl createExtension(ExtendedActorSystem system) {
        return new Impl(system);
    }

    public static class Impl implements Extension {
        private static final Logger logger = Logger.getLogger(Impl.class.getName());
        private final ConcurrentHashMap<String, ZooModel<NDList, NDList>> models = new ConcurrentHashMap<>();

        Impl(ExtendedActorSystem system) {
            system.registerOnTermination(() -> {
                models.values().forEach(model -> { try { model.close(); } catch (Exception ignored) { } });
                models.clear();
            });
        }

        /** The model's own one-step scales (standard deviation of its targets: dh_std, geo_std), written by ml/scene/export.py. */
        public SceneModelScales scales(String name) {
            try (InputStream in = SceneModelExtension.class.getResourceAsStream("/models/scene/" + name + "/scales.json")) {
                if (in == null) throw new IllegalStateException("scales.json not found for scene model " + name);
                com.fasterxml.jackson.databind.JsonNode json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(in);
                double[] driveChange = new double[SceneEncoding.DRIVES];
                double[] geometry = new double[SceneEncoding.GEOMETRY_OUTPUTS];
                for (int drive = 0; drive < driveChange.length; drive++) driveChange[drive] = json.get("dh_std").get(drive).asDouble();
                for (int output = 0; output < geometry.length; output++) geometry[output] = json.get("geo_std").get(output).asDouble();
                return new SceneModelScales(driveChange, geometry);
            } catch (IOException exception) {
                throw new IllegalStateException(exception);
            }
        }

        /** The module named {@code name} (v3/v5 one step of history, v4/v6/v7 24-cycle window; v5/v6/v7 read 14 numbers per slot); loaded once per JVM. */
        public ZooModel<NDList, NDList> model(String name) {
            return module(name, "scene_model");
        }

        /** What the planner runs for the model named {@code name}: v6 and v7 the history encoder and the rest of the model, the others {@link #model}. */
        public PlannerModules plannerModules(String name) {
            if ("v6".equals(name) || "v7".equals(name)) return new PlannerModules(module(name, "scene_body"), module(name, "scene_history"));
            return new PlannerModules(model(name), null);
        }

        private ZooModel<NDList, NDList> module(String name, String file) {
            return models.computeIfAbsent(name + "/" + file, path -> {
                try {
                    Path dir = Files.createTempDirectory("dl2l-scene-" + name + "-");
                    try (InputStream in = SceneModelExtension.class.getResourceAsStream("/models/scene/" + path + ".pt")) {
                        if (in == null) throw new IllegalStateException("scene model not found on the classpath: " + path);
                        Files.copy(in, dir.resolve(file + ".pt"), StandardCopyOption.REPLACE_EXISTING);
                    }
                    ZooModel<NDList, NDList> model = Criteria.builder().setTypes(NDList.class, NDList.class).optModelPath(dir)
                            .optModelName(file).optEngine("PyTorch").optTranslator(new NoopTranslator()).build().loadModel();
                    logger.info("SceneModelExtension: loaded scene model " + path);
                    return model;
                } catch (IOException | ModelNotFoundException | MalformedModelException exception) {
                    throw new IllegalStateException("could not load scene model " + path, exception);
                }
            });
        }
    }
}
