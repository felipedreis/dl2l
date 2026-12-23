package br.cefetmg.lsi.l2l.creature.planner;

import java.util.List;

/**
 * One plan made from a cycle's scene.
 *
 * @param values every first (act, target) with its value, in the order the search expanded them
 * @param best   the one taken (the highest value, ties at random); one of {@code values}
 * @param millis how long the plan took, in milliseconds
 */
public record ScenePlan(List<CandidateValue> values, CandidateValue best, double millis) { }
