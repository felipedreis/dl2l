package br.cefetmg.lsi.l2l.creature.arbiter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EstimateTest {

    @Test
    void acceptsValidValuesAndExposesAccessors() {
        Estimate estimate = new Estimate(1.5, 0.2, 0.7);
        assertEquals(1.5, estimate.qValue(), 0.0);
        assertEquals(0.2, estimate.se(), 0.0);
        assertEquals(0.7, estimate.sigma(), 0.0);
    }

    @Test
    void zeroSpreadsAreValid() {
        Estimate estimate = new Estimate(0.0, 0.0, 0.0);
        assertEquals(0.0, estimate.se(), 0.0);
        assertEquals(0.0, estimate.sigma(), 0.0);
    }

    @Test
    void negativeQIsAllowed() {
        Estimate estimate = new Estimate(-3.25, 0.1, 0.1);
        assertEquals(-3.25, estimate.qValue(), 0.0);
    }

    @Test
    void rejectsNonFiniteQ() {
        assertThrows(IllegalArgumentException.class, () -> new Estimate(Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Estimate(Double.POSITIVE_INFINITY, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Estimate(Double.NEGATIVE_INFINITY, 0, 0));
    }

    @Test
    void rejectsNonFiniteSe() {
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0, Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0, Double.POSITIVE_INFINITY, 0));
    }

    @Test
    void rejectsNonFiniteSigma() {
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0, 0, Double.POSITIVE_INFINITY));
    }

    @Test
    void rejectsNegativeSeAndSigma() {
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0, -0.1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0, 0, -0.1));
    }

    @Test
    void equalityIsByValue() {
        assertEquals(new Estimate(1, 2, 3), new Estimate(1, 2, 3));
        assertEquals(new Estimate(1, 2, 3).hashCode(), new Estimate(1, 2, 3).hashCode());
        assertNotEquals(new Estimate(1, 2, 3), new Estimate(1, 2, 4));
    }

    @Test
    void withSeScaledMultipliesOnlySe() {
        Estimate estimate = new Estimate(1.5, 0.4, 0.7);
        Estimate scaled = estimate.withSeScaled(2.5);
        assertEquals(new Estimate(1.5, 1.0, 0.7), scaled);
        // The receiver is immutable and unchanged.
        assertEquals(0.4, estimate.se(), 0.0);
    }

    @Test
    void withSeScaledByZeroKeepsSeZero() {
        assertEquals(new Estimate(-1, 0, 0.5), new Estimate(-1, 0.3, 0.5).withSeScaled(0));
    }

    @Test
    void withSeScaledRejectsInvalidFactor() {
        Estimate estimate = new Estimate(1, 1, 1);
        assertThrows(IllegalArgumentException.class, () -> estimate.withSeScaled(-0.5));
        assertThrows(IllegalArgumentException.class, () -> estimate.withSeScaled(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> estimate.withSeScaled(Double.POSITIVE_INFINITY));
    }

    // ---- Basis and abstention (docs/plans/operant-kalman-and-stop-rule.md) ----

    @Test
    void anEstimateIsObservedByDefaultAndAbstainIsTheOnlyNonFiniteOne() {
        assertEquals(Estimate.Basis.OBSERVED, new Estimate(0.1, 0.2, 0.3).basis());
        assertEquals(Estimate.Basis.OBSERVED, new Estimate(0.1, 0.2, 0.3, 4.0).basis());
        Estimate estimate = Estimate.abstain();
        assertTrue(estimate.abstains());
        assertTrue(Double.isNaN(estimate.qValue()) && Double.isNaN(estimate.sigma()) && estimate.se() == Double.POSITIVE_INFINITY);
        assertThrows(IllegalArgumentException.class, () -> new Estimate(Double.NaN, 0.2, 0.3));
        assertThrows(IllegalArgumentException.class, () -> new Estimate(0.1, Double.POSITIVE_INFINITY, 0.3));
    }

    @Test
    void anAbstainingEstimateCannotBeBuiltWithNumbers() {
        assertThrows(IllegalArgumentException.class,
                () -> new Estimate(0.1, 0.2, 0.3, Double.NaN, Estimate.Basis.ABSTAIN));
        assertThrows(IllegalArgumentException.class,
                () -> new Estimate(0.1, 0.2, 0.3, Double.NaN, null));
    }

    @Test
    void scalingAnAbstainingEstimateReturnsItUnchangedAndAPooledOneKeepsItsBasis() {
        assertSame(Estimate.abstain(), Estimate.abstain().withSeScaled(3.0));
        Estimate pooled = new Estimate(0.1, 0.2, 0.3, Double.NaN, Estimate.Basis.POOLED_PRIOR);
        assertEquals(Estimate.Basis.POOLED_PRIOR, pooled.withSeScaled(2.0).basis());
        assertEquals(0.4, pooled.withSeScaled(2.0).se(), 1e-12);
    }
}
