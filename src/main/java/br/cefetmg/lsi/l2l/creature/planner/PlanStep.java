package br.cefetmg.lsi.l2l.creature.planner;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.common.ActionType;

/**
 * One step of the plan still to execute.
 *
 * @param action        the act
 * @param target        the id of the object it acts on
 * @param expectedScene the scene the model predicted for the cycle this step is due in (the scene before the step)
 */
record PlanStep(ActionType action, SequentialId target, SceneState expectedScene) { }
