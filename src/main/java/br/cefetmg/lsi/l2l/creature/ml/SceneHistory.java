package br.cefetmg.lsi.l2l.creature.ml;

import br.cefetmg.lsi.l2l.creature.common.ActionType;

import java.util.Arrays;

/** The creature's own record of its last cycles (act taken, drives seen), from which the scene models' history inputs are built (ml/scene/data.py). */
class SceneHistory {
    private static final int RING = 64;
    private final long[] cycle = new long[RING];
    private final int[] action = new int[RING];
    private final double[][] h = new double[RING][];

    SceneHistory() { Arrays.fill(cycle, Long.MIN_VALUE); }

    private static int idx(long c) { return (int) Math.floorMod(c, (long) RING); }

    void record(long c, ActionType executed, double[] levels) {
        int i = idx(c);
        cycle[i] = c;
        action[i] = Arrays.asList(SceneShadow.ACTIONS).indexOf(executed);
        h[i] = levels.clone();
    }

    private double[] hAt(long c) { int i = idx(c); return cycle[i] == c ? h[i] : null; }

    /** Token at lag l (1 = the previous cycle): the act at t-l and h_{t-l+1} - h_{t-l}; act -1 and zeros where the record does not reach. */
    void token(long t, int lag, double[] hNow, long[] actionOut, int ai, float[] dhOut, int di) {
        double[] h0 = hAt(t - lag);
        double[] h1 = lag == 1 ? hNow : hAt(t - lag + 1);
        if (h0 == null || h1 == null) { actionOut[ai] = -1; return; }
        actionOut[ai] = action[idx(t - lag)];
        for (int d = 0; d < SceneShadow.N_DRV; d++) dhOut[di + d] = (float) (h1[d] - h0[d]);
    }
}
