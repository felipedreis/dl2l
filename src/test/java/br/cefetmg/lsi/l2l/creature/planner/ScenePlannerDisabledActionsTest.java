package br.cefetmg.lsi.l2l.creature.planner;

import akka.actor.ActorSystem;
import br.cefetmg.lsi.l2l.cluster.settings.DisabledActions;
import br.cefetmg.lsi.l2l.cluster.settings.PlannerSettings;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.creature.common.Perception;
import br.cefetmg.lsi.l2l.creature.ml.SceneModelExtension;
import br.cefetmg.lsi.l2l.world.FruitType;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.Test;
import scala.concurrent.Await;
import scala.concurrent.duration.Duration;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;

class ScenePlannerDisabledActionsTest {

    @Test
    void aDisabledActionIsNotPlanned() throws Exception {
        ActorSystem system = ActorSystem.create("planner-disabled", ConfigFactory.parseString("akka.actor.provider=local"));
        try (ScenePlanner planner = new ScenePlanner(SceneModelExtension.of(system),
                new PlannerSettings("v3", 3, 2, 0.95, 0.0), 7L, DisabledActions.of(List.of("observe")))) {
            List<Perception> scene = List.of(new Perception(FruitType.RED_APPLE, new SequentialId(1L), 80, 0.3));
            ScenePlan plan = planner.plan(1, scene, new double[]{1.0, 0.5, 0.18, 0.18});
            assertFalse(plan.values().isEmpty());
            assertFalse(plan.values().stream().anyMatch(value -> value.action() == ActionType.OBSERVE));
        } finally {
            Await.ready(system.terminate(), Duration.create(30, TimeUnit.SECONDS));
        }
    }
}
