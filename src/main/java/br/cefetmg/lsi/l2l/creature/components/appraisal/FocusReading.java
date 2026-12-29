package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.creature.arbiter.FocusEvent;
import br.cefetmg.lsi.l2l.creature.components.Emotion;

import java.util.List;

/**
 * What the drives say in one cycle.
 *
 * @param regulated  the emotion the selection filters regulate
 * @param focalDrive the focal drive of the decision; null when the tracker is off or no episode is open
 * @param levels     drive levels in {@code FocusTracker.DRIVES} order; null when the tracker is off
 * @param events     the tracker's episode events of this cycle; empty when none
 */
public record FocusReading(Emotion regulated, String focalDrive, double[] levels, List<FocusEvent> events) {
}
