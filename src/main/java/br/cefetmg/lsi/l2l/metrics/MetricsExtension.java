package br.cefetmg.lsi.l2l.metrics;

import akka.NotUsed;
import akka.actor.AbstractExtensionId;
import akka.actor.ActorSystem;
import akka.actor.ExtendedActorSystem;
import akka.actor.Extension;
import akka.http.javadsl.ConnectHttp;
import akka.http.javadsl.Http;
import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;
import akka.stream.Materializer;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.prometheus.PrometheusConfig;
import io.micrometer.prometheus.PrometheusMeterRegistry;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * Akka Extension that creates one Micrometer/Prometheus registry per JVM node
 * and exposes it over HTTP for scraping. Creature components read/write metrics
 * exclusively through MetricsExtension.of(system) — never by holding a direct
 * reference to another actor's state.
 *
 * Usage: MetricsExtension.of(context().system()).setGauge("dl2l_creature_arousal", creatureId, value)
 */
public class MetricsExtension extends AbstractExtensionId<MetricsExtension.Impl> {

    public static final MetricsExtension Id = new MetricsExtension();

    public static Impl of(ActorSystem system) {
        return system.registerExtension(Id);
    }

    @Override
    public Impl createExtension(ExtendedActorSystem system) {
        return new Impl(system);
    }

    // -------------------------------------------------------------------------

    public static class Impl extends AllDirectives implements Extension {

        private static final Logger logger = Logger.getLogger(Impl.class.getName());
        private static final String HOST = "0.0.0.0";
        // Every role's JVM calls MetricsExtension.of(system) unconditionally (see Main.java),
        // and on CCAD all four roles share the node's network namespace (no per-container
        // ports like docker-compose) — so a fixed port here means only the first JVM to bind
        // wins and the rest fail silently. METRICS_PORT lets run_trial.sh.j2 give each role
        // its own port; unset (the default everywhere else — local/Pi docker-compose already
        // isolates each role in its own container/network namespace) behavior is unchanged.
        private static final int PORT = Integer.parseInt(
                System.getenv().getOrDefault("METRICS_PORT", "9091"));

        private final PrometheusMeterRegistry registry;

        // Keeps a strong reference to each gauge's backing value so Micrometer's
        // internal weak reference to it never gets collected between updates.
        private final ConcurrentHashMap<String, AtomicReference<Double>> gaugeHolders =
                new ConcurrentHashMap<>();

        Impl(ExtendedActorSystem system) {
            registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);

            String simulation = system.settings().config().hasPath("dl2l.metrics.simulation-name")
                    ? system.settings().config().getString("dl2l.metrics.simulation-name")
                    : "unknown";
            String trial = system.settings().config().hasPath("dl2l.metrics.trial-id")
                    ? system.settings().config().getString("dl2l.metrics.trial-id")
                    : "local";
            registry.config().commonTags("simulation", simulation, "trial", trial);

            // Standard JVM/OS binders — added to diagnose a CCAD node-specific
            // per-creature cognitive-cycle-rate suppression found in
            // 20260717_memory_vs_wm_dense_scarce (some nodes showed ~6-8x fewer
            // PartialAppraisal cycles than others for no code-level reason). GC
            // pauses and CPU saturation were two of the leading candidates that
            // couldn't be ruled in or out from the existing telemetry.
            new JvmGcMetrics().bindTo(registry);
            new JvmMemoryMetrics().bindTo(registry);
            new JvmThreadMetrics().bindTo(registry);
            new ProcessorMetrics().bindTo(registry);

            bindHttpServer(system);

            system.registerOnTermination(() -> {
                // In-memory registry; nothing external to flush or close.
            });
        }

        public PrometheusMeterRegistry registry() {
            return registry;
        }

        /**
         * Get-or-create a per-creature gauge and set its current value.
         * Safe to call every tick from any actor/thread — Micrometer registries
         * and AtomicReference are both thread-safe.
         */
        public void setGauge(String name, String creatureId, double value) {
            gaugeHolders.computeIfAbsent(name + "|" + creatureId, holderKey ->
                    registry.gauge(name, Tags.of("creature", creatureId),
                            new AtomicReference<>(value), AtomicReference::get)
            ).set(value);
        }

        /**
         * Get-or-create a per-creature gauge carrying one extra dimension - e.g. one series
         * per (creature, emotion) rather than a single collapsed value - and set it.
         *
         * <p>The extra tag is part of the holder key, not just the Micrometer tag set:
         * keying on name+creature alone would make every emotion of one creature share a
         * single {@link AtomicReference}, so the last one written each cycle would overwrite
         * the rest and all four series would report the same number.
         *
         * <p>Multiplies series count by the tag's cardinality - keep that bounded (see
         * {@code EmotionalSystemActor.CONFIGURABLE}, four values) rather than passing anything
         * unbounded like an object id.
         */
        public void setGauge(String name, String creatureId, String tagKey, String tagValue, double value) {
            gaugeHolders.computeIfAbsent(name + "|" + creatureId + "|" + tagKey + "=" + tagValue, holderKey ->
                    registry.gauge(name, Tags.of("creature", creatureId, tagKey, tagValue),
                            new AtomicReference<>(value), AtomicReference::get)
            ).set(value);
        }

        /**
         * Get-or-create a role/cluster-level gauge with no per-creature dimension
         * (simulation lifecycle, live population count, ...) and set its value.
         */
        public void setGauge(String name, double value) {
            gaugeHolders.computeIfAbsent(name, holderKey ->
                    registry.gauge(name, new AtomicReference<>(value), AtomicReference::get)
            ).set(value);
        }

        /** Get-or-create a single-tag counter and increment it by 1. */
        public void incrementCounter(String name, String tagKey, String tagValue) {
            registry.counter(name, Tags.of(tagKey, tagValue)).increment();
        }

        private void bindHttpServer(ExtendedActorSystem system) {
            Materializer materializer = Materializer.matFromSystem(system);
            Route route = path("metrics", () -> complete(registry.scrape()));

            Http.get(system)
                    .bindAndHandle(route.flow(system, materializer),
                            ConnectHttp.toHost(HOST, PORT), materializer)
                    .<NotUsed>thenApply(binding -> {
                        system.log().info("MetricsExtension: /metrics exposed at http://{}:{}/metrics", HOST, PORT);
                        return null;
                    })
                    .exceptionally(ex -> {
                        logger.severe("MetricsExtension: failed to bind metrics HTTP server: " + ex.getMessage());
                        return null;
                    });
        }
    }
}
