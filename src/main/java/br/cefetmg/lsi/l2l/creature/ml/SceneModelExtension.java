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
 * name (v3, v4), loaded from {@code /models/scene/<name>/scene_model.pt} on first use. Creatures open their own Predictor on it.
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
                models.values().forEach(m -> { try { m.close(); } catch (Exception ignored) { } });
                models.clear();
            });
        }

        /** The module named {@code name} ("v3" one step of history, "v4" 24-cycle window); loaded once per JVM. */
        public ZooModel<NDList, NDList> model(String name) {
            return models.computeIfAbsent(name, n -> {
                try {
                    Path dir = Files.createTempDirectory("dl2l-scene-" + n + "-");
                    try (InputStream in = SceneModelExtension.class.getResourceAsStream("/models/scene/" + n + "/scene_model.pt")) {
                        if (in == null) throw new IllegalStateException("scene model not found on the classpath: " + n);
                        Files.copy(in, dir.resolve("scene_model.pt"), StandardCopyOption.REPLACE_EXISTING);
                    }
                    ZooModel<NDList, NDList> m = Criteria.builder().setTypes(NDList.class, NDList.class).optModelPath(dir)
                            .optModelName("scene_model").optEngine("PyTorch").optTranslator(new NoopTranslator()).build().loadModel();
                    logger.info("SceneModelExtension: loaded scene model " + n);
                    return m;
                } catch (IOException | ModelNotFoundException | MalformedModelException e) {
                    throw new IllegalStateException("could not load scene model " + n, e);
                }
            });
        }
    }
}
