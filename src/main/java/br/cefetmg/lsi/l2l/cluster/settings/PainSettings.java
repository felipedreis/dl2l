package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.common.Constants;

import java.io.Serializable;

/**
 * How pain follows the creature's clock (docs/plans/pain-recovery-on-the-clock.md). The default is the old behaviour.
 *
 * @param recoveryOnClock    false = pain recovers in a self-message loop that runs at computer speed (old); true = it recovers
 *                           by elapsed time, once per cognitive cycle, sent by PartialAppraisal
 * @param recoveryRate       pain recovered per nominal cycle (1 / TARGET_CYCLE_HZ s); used only when {@code recoveryOnClock}
 * @param contactOncePerTouch false = a cactus contact gives its pain at every detector reply (old); true = once for each touch
 */
public record PainSettings(boolean recoveryOnClock, double recoveryRate, boolean contactOncePerTouch) implements Serializable {

    /** Old behaviour: the loop, and contact pain at every detector reply. */
    public static final PainSettings DEFAULTS = new PainSettings(false, Constants.PAIN_IMMUNE_RATE, false);

    public PainSettings {
        if (!Double.isFinite(recoveryRate) || recoveryRate <= 0.0) {
            throw new IllegalArgumentException("painRecoveryRate must be finite and above 0: " + recoveryRate);
        }
    }
}
