package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.cluster.settings.ActiveEmotions;
import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.Creature;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.stimuli.TediumStimulus;

import java.util.function.Supplier;

/**
 * Regulates the tedium affect from the selected action, with a {@link TediumStimulus}.
 *
 * <p>This pathway is only active when the neuromodulator loop is <em>disabled</em>. When neuromodulation is on, tedium
 * is regulated by dopamine absence in NeuromodulatorSystem — re-applying it here would double-count the effect. WANDER
 * relieves tedium (novelty); OBSERVE increases it (passive fixation); all other non-sleep actions apply a mild idle
 * rate. Nothing is sent when tedium is not active.
 *
 * @deprecated tedium is deprecated for now; curiosity-driven exploration may replace it.
 */
@Deprecated
public final class TediumRegulation {

    private final SequentialId id;
    private final Supplier<SequentialId> stimulusIds;
    private final Creature creature;
    private final boolean enabled;

    public TediumRegulation(SequentialId id, Supplier<SequentialId> stimulusIds, Creature creature,
                            ActiveEmotions activeEmotions, LearningSettings settings) {
        this.id = id;
        this.stimulusIds = stimulusIds;
        this.creature = creature;
        this.enabled = activeEmotions.contains(Constants.TEDIUM) && !settings.isNeuromodulatorLoopActive();
    }

    public void onSelected(ActionType selectedAction) {
        if (!enabled || selectedAction == ActionType.SLEEP) return;

        double delta = switch (selectedAction) {
            case WANDER  -> -Constants.TEDIUM_WANDER_RELIEF;
            case OBSERVE ->  Constants.TEDIUM_OBSERVE_RATE;
            default      ->  Constants.TEDIUM_IDLE_RATE;
        };

        creature.homeostatic().tell(new TediumStimulus(id, stimulusIds.get(), delta, selectedAction));
    }
}
