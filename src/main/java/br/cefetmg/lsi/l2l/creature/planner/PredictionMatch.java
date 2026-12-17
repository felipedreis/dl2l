package br.cefetmg.lsi.l2l.creature.planner;

/**
 * How well a kept plan's predicted changes match the changes observed since it was made (see {@link PredictionComparison}).
 *
 * @param correlation Pearson correlation of predicted against observed changes, NaN when either has no variation
 * @param planError   mean squared error of the predicted changes, in the model's one-step units
 * @param stillError  mean squared error of predicting no change at all (the mean squared observed change)
 */
record PredictionMatch(double correlation, double planError, double stillError) {

    /** Nothing was compared (the plan was dropped before the comparison). */
    static final PredictionMatch NONE = new PredictionMatch(Double.NaN, Double.NaN, Double.NaN);
}
