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

        /** The module named {@code name} (v3/v5 one step of history, v4/v6 24-cycle window; v5/v6 read 14 numbers per slot); loaded once per JVM. */
        public ZooModel<NDList, NDList> model(String name) {
            return models.computeIfAbsent(name, modelName -> {
                try {
                    Path dir = Files.createTempDirectory("dl2l-scene-" + modelName + "-");
                    try (InputStream in = SceneModelExtension.class.getResourceAsStream("/models/scene/" + modelName + "/scene_model.pt")) {
                        if (in == null) throw new IllegalStateException("scene model not found on the classpath: " + modelName);
                        Files.copy(in, dir.resolve("scene_model.pt"), StandardCopyOption.REPLACE_EXISTING);
                    }
                    ZooModel<NDList, NDList> model = Criteria.builder().setTypes(NDList.class, NDList.class).optModelPath(dir)
                            .optModelName("scene_model").optEngine("PyTorch").optTranslator(new NoopTranslator()).build().loadModel();
                    logger.info("SceneModelExtension: loaded scene model " + modelName);
                    return model;
                } catch (IOException | ModelNotFoundException | MalformedModelException exception) {
                    throw new IllegalStateException("could not load scene model " + modelName, exception);
                }
            });
        }
    }
}
