package br.cefetmg.lsi.l2l.creature.planner;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.InteractionState;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** Where a plan's time goes (prints; no assertion); a typical 5-object scene, every object seen (the sense matters to v5/v6 only). Run on demand: mvn test -Dtest=ScenePlannerBenchTest */
class ScenePlannerBenchTest {

    private static final int WARM_UP_PLANS = 3;
    private static final int MEASURED_PLANS = 10;
    private static final double NANOS_PER_MILLI = 1e6;

    public static void main(String[] args) { new ScenePlannerBenchTest().whereThePlanTimeGoes(); System.exit(0); }

    @Test
    void whereThePlanTimeGoes() {
        ActorSystem system = ActorSystem.create("bench", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        SceneModelExtension.Impl extension = SceneModelExtension.of(system);
        List<Perception> scene = new ArrayList<>();
        scene.add(new Perception(FruitType.RED_APPLE, new SequentialId(1L), 80, 0.3, InteractionState.SEEING));
        scene.add(new Perception(FruitType.GREEN_APPLE, new SequentialId(2L), 40, -0.5, InteractionState.SEEING));
        scene.add(new Perception(FruitType.GRAY_APPLE, new SequentialId(3L), 120, 1.0, InteractionState.SEEING));
        scene.add(new Perception(PlantType.CACTUS, new SequentialId(4L), 60, 2.0, InteractionState.SEEING));
        scene.add(new Perception(PlantType.ALOE, new SequentialId(5L), 100, -1.2, InteractionState.SEEING));
        double[] levels = {1.5, 0.5, 0.2, 0.4};
        for (String model : List.of("v3", "v4", "v5", "v6")) {
            for (int[] depthAndBeam : new int[][]{{10, 2}, {10, 1}, {5, 2}, {3, 2}}) {
                bench(extension, new PlannerSettings(model, depthAndBeam[0], depthAndBeam[1], 0.95), scene, levels);
            }
        }
        system.terminate();
    }

    private static void bench(SceneModelExtension.Impl extension, PlannerSettings settings, List<Perception> scene, double[] levels) {
        try (ScenePlanner planner = new ScenePlanner(extension, settings, 1L)) {
            for (int warmUp = 0; warmUp < WARM_UP_PLANS; warmUp++) planner.plan(100 + warmUp, scene, levels);
            double total = 0, build = 0, model = 0, apply = 0, affordance = 0;
            PlanCost cost = planner.lastPlanCost();
            for (int plan = 0; plan < MEASURED_PLANS; plan++) {
                total += planner.plan(200 + plan, scene, levels).millis();
                build += cost.buildNanos() / NANOS_PER_MILLI;
                model += cost.modelNanos() / NANOS_PER_MILLI;
                apply += cost.applyNanos() / NANOS_PER_MILLI;
                affordance += cost.affordanceNanos() / NANOS_PER_MILLI;
            }
            System.out.printf("BENCH %s depth %d beam %d: %.0f ms/plan | build %.0f, model %.0f, apply %.0f, afford %.0f ms | rows %d in %d calls%n",
                    settings.model(), settings.depth(), settings.beam(), total / MEASURED_PLANS, build / MEASURED_PLANS, model / MEASURED_PLANS,
                    apply / MEASURED_PLANS, affordance / MEASURED_PLANS, cost.rows(), cost.modelCalls());
        }
    }
}
