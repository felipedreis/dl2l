package br.cefetmg.lsi.l2l.creature.planner;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** Where a plan's time goes (prints; no assertion). Run on demand: mvn test -Dtest=ScenePlannerBenchTest */
class ScenePlannerBenchTest {
    public static void main(String[] args) { new ScenePlannerBenchTest().whereThePlanTimeGoes(); System.exit(0); }

    @Test
    void whereThePlanTimeGoes() {
        ActorSystem system = ActorSystem.create("bench", com.typesafe.config.ConfigFactory.parseString("akka.actor.provider=local"));
        SceneModelExtension.Impl ext = SceneModelExtension.of(system);
        List<Perception> scene = new ArrayList<>();
        scene.add(new Perception(FruitType.RED_APPLE, new SequentialId(1L), 80, 0.3));
        scene.add(new Perception(FruitType.GREEN_APPLE, new SequentialId(2L), 40, -0.5));
        scene.add(new Perception(FruitType.GRAY_APPLE, new SequentialId(3L), 120, 1.0));
        scene.add(new Perception(PlantType.CACTUS, new SequentialId(4L), 60, 2.0));
        scene.add(new Perception(PlantType.ALOE, new SequentialId(5L), 100, -1.2));
        double[] h = {1.5, 0.5, 0.2, 0.4};
        for (String model : List.of("v3", "v4")) {
            for (int[] cfg : new int[][]{{10, 2}, {10, 1}, {5, 2}, {3, 2}}) {
                ScenePlanner p = new ScenePlanner(ext, new PlannerSettings(model, cfg[0], cfg[1], 0.95), 1L);
                for (int w = 0; w < 3; w++) p.plan(100 + w, scene, h); // warm up
                int n = 10;
                double total = 0, build = 0, mdl = 0, apply = 0, aff = 0;
                int rows = 0, calls = 0;
                for (int i = 0; i < n; i++) {
                    ScenePlanner.Plan pl = p.plan(200 + i, scene, h);
                    total += pl.millis(); build += p.nsBuild / 1e6; mdl += p.nsModel / 1e6; apply += p.nsApply / 1e6; aff += p.nsAfford / 1e6;
                    rows = p.lastRows; calls = p.lastCalls;
                }
                System.out.printf("BENCH %s depth %d beam %d: %.0f ms/plan | build %.0f, model %.0f, apply %.0f, afford %.0f ms | rows %d in %d calls%n",
                        model, cfg[0], cfg[1], total / n, build / n, mdl / n, apply / n, aff / n, rows, calls);
                p.close();
            }
        }
        system.terminate();
    }
}
