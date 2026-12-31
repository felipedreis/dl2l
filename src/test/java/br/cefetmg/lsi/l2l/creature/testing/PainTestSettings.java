package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.cluster.settings.LearningSettings;
import br.cefetmg.lsi.l2l.cluster.settings.PainSettings;
import br.cefetmg.lsi.l2l.creature.arbiter.EngramKeyEncoder;
import br.cefetmg.lsi.l2l.creature.arbiter.FocusTracker;
import br.cefetmg.lsi.l2l.creature.bd.ActionSelectionType;
import br.cefetmg.lsi.l2l.creature.conditioning.expectancy.ExpectancyMode;

import java.util.List;

/** Learning settings of the pain tests: the usual test creature (filter TARGET_DISTANCE only) with the given pain settings. */
public final class PainTestSettings {

    private PainTestSettings() {
    }

    public static LearningSettings with(PainSettings pain) {
        return new LearningSettings(true, false, List.of(ActionSelectionType.TARGET_DISTANCE),
                false, ExpectancyMode.DISCRETE, false, false, false, false,
                true, false, false, LearningSettings.ActionSelectorMode.FILTER_BASED,
                FocusTracker.Params.defaults().thetaOn(), FocusTracker.Params.defaults().thetaOff(),
                true, LearningSettings.ActionTendencySet.CAMPOS, false, false, EngramKeyEncoder.DEFAULT_LAMBDA,
                true, LearningSettings.OperantKind.WELFORD, LearningSettings.ArbiterStopRule.TOP_TWO, true,
                LearningSettings.DEFAULT_ARBITER_THETA, false, LearningSettings.DEFAULT_ARBITER_EPSILON,
                LearningSettings.DEFAULT_APPROACH_COMMITMENT, LearningSettings.DEFAULT_APPROACH_COMMITMENT_MAX_CYCLES,
                "", null, pain);
    }
}
