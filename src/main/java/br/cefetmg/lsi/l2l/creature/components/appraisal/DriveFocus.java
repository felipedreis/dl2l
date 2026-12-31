package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusEvent;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.components.Emotion;
import br.cefetmg.lsi.l2l.stimuli.EmotionalStimulus;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Picks the emotion a cycle regulates. With {@code focalDriveEnabled} (issue #99) it is the
 * {@link FocusTracker}'s focal drive; while no episode is open (every drive in its equilibrium band), and with
 * the flag off, it is the most-aroused emotion.
 */
public final class DriveFocus {

    /** Null when the flag is off. */
    private final FocusTracker tracker;

    public DriveFocus(LearningSettings settings) {
        tracker = settings.isFocalDriveEnabled() ? newTracker(settings) : null;
    }

    private static FocusTracker newTracker(LearningSettings settings) {
        FocusTracker.Params defaults = FocusTracker.Params.defaults();
        return new FocusTracker(new FocusTracker.Params(settings.getFocusThetaOn(),
                settings.getFocusThetaOff(), defaults.delta(), defaults.thetaCrit(), defaults.tMax(),
                defaults.resumeWindow(), defaults.hStar(), defaults.scale()));
    }

    /** Whether there is a tracker, and so an episode buffer to tell about decisions. */
    public boolean isTracking() {
        return tracker != null;
    }

    /** Advances the tracker by one cycle; call once per cycle. */
    public FocusReading read(long cycle, EmotionalStimulus emotional) {
        if (tracker == null) {
            return new FocusReading(emotional.getMaxEmotion(), null, null, List.of());
        }
        Map<String, Double> levels = new HashMap<>();
        emotional.drives.forEach((name, emotion) -> levels.put(name, emotion.getLevel()));
        List<FocusEvent> events = tracker.update((int) cycle, levels);
        double[] driveLevels = levelVector(levels);
        Optional<String> focal = tracker.focalDrive();
        String focalDrive = focal.isPresent() && emotional.drives.containsKey(focal.get()) ? focal.get() : null;
        Emotion regulated = focalDrive != null ? emotional.drives.get(focalDrive) : emotional.getMaxEmotion();
        return new FocusReading(regulated, focalDrive, driveLevels, events);
    }

    /** Issue #110: drive levels in {@link FocusTracker#DRIVES} order; a drive missing from the map is at H*. */
    private static double[] levelVector(Map<String, Double> levels) {
        double[] driveLevels = new double[FocusTracker.DRIVES.size()];
        for (int i = 0; i < driveLevels.length; i++) {
            driveLevels[i] = levels.getOrDefault(FocusTracker.DRIVES.get(i), Constants.MIN_AROUSAL_LEVEL);
        }
        return driveLevels;
    }
}
