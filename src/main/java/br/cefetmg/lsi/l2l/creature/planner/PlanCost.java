package br.cefetmg.lsi.l2l.creature.planner;

/**
 * Where the last plan's time went and how large it was, for the benchmark ({@code ScenePlannerBenchTest}): nanoseconds spent
 * building model inputs, in the model, applying its outputs and in the affordance rules; rows sent to the model and model calls.
 * Reset at the start of every plan; written only by the planner's own thread.
 */
public final class PlanCost {

    private long buildNanos;
    private long modelNanos;
    private long applyNanos;
    private long affordanceNanos;
    private int rows;
    private int modelCalls;

    void reset() {
        buildNanos = 0;
        modelNanos = 0;
        applyNanos = 0;
        affordanceNanos = 0;
        rows = 0;
        modelCalls = 0;
    }

    void addBuild(long nanos) { buildNanos += nanos; }

    void addModelCall(long nanos) {
        modelNanos += nanos;
        modelCalls++;
    }

    /** Model time of a split model's history encoder; not one of the {@link #modelCalls}, which count the calls that carry the rows. */
    void addEncoding(long nanos) { modelNanos += nanos; }

    void addApply(long nanos) { applyNanos += nanos; }

    void addAffordance(long nanos) { affordanceNanos += nanos; }

    void addRows(int count) { rows += count; }

    public long buildNanos() { return buildNanos; }

    public long modelNanos() { return modelNanos; }

    public long applyNanos() { return applyNanos; }

    public long affordanceNanos() { return affordanceNanos; }

    public int rows() { return rows; }

    public int modelCalls() { return modelCalls; }
}
