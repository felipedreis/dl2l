package br.cefetmg.lsi.l2l.creature.components.appraisal;

import br.cefetmg.lsi.l2l.stimuli.EndocrineState;
import br.cefetmg.lsi.l2l.stimuli.NeuromodulatorState;

/**
 * The latest tonic snapshots an appraisal has received. All are eventually consistent: a snapshot may lag one
 * cognitive cycle behind the true level. Owned by one component and used on its thread only.
 *
 * <p>Deprecated path (issue #140): the neuromodulatory and endocrine layers stay default-off.
 */
public final class TonicLevels {

    private double dopamine;
    private double serotonin;
    private double orexin;
    private double cortisol;

    public void update(NeuromodulatorState state) {
        dopamine  = state.dopamineTonic;
        serotonin = state.serotoninTonic;
        orexin    = state.orexinTonic;
    }

    /**
     * The cortisol level of the HPA-axis broadcast. STRESS itself is regulated by the endocrine system on the
     * emotional system, so it is not applied again here.
     */
    public void update(EndocrineState state) {
        cortisol = state.cortisolTonic;
    }

    public double dopamine() {
        return dopamine;
    }

    public double serotonin() {
        return serotonin;
    }

    public double orexin() {
        return orexin;
    }

    public double cortisol() {
        return cortisol;
    }
}
