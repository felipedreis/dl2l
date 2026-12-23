package br.cefetmg.lsi.l2l.creature.ml;

import ai.djl.ndarray.NDList;
import ai.djl.repository.zoo.ZooModel;

/**
 * The modules one planner step runs.
 *
 * @param rows           one output row per (scene, target, act)
 * @param historyEncoder when not null, the history window goes through this once per scene and {@code rows} reads its output in place
 *                       of the window; null when {@code rows} reads the history itself
 */
public record PlannerModules(ZooModel<NDList, NDList> rows, ZooModel<NDList, NDList> historyEncoder) { }
