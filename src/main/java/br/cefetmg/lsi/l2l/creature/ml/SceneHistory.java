package br.cefetmg.lsi.l2l.creature.ml;

import br.cefetmg.lsi.l2l.creature.common.ActionType;

import java.util.Arrays;

/**
 * The creature's own record of its last cycles (act taken, drives seen), from which the scene models' history inputs are built
 * (ml/scene/data.py). A ring buffer: a cycle older than the ring, or one never recorded, reads as missing.
 */
public final class SceneHistory {

    /** Cycles kept; more than the longest window a model reads ({@link SceneEncoding#HISTORY_WINDOW}). */
    private static final int RING_SIZE = 64;
    private final long[] cycleAt = new long[RING_SIZE];
    private final int[] actionAt = new int[RING_SIZE];
    private final double[][] levelsAt = new double[RING_SIZE][];

    public SceneHistory() {
        Arrays.fill(cycleAt, Long.MIN_VALUE);
    }

    private static int ringIndex(long cycle) {
        return (int) Math.floorMod(cycle, (long) RING_SIZE);
    }

    /** What the creature did in {@code cycle} and the drives it saw then. */
    public void record(long cycle, ActionType executed, double[] levels) {
        int index = ringIndex(cycle);
        cycleAt[index] = cycle;
        actionAt[index] = SceneEncoding.actionIndex(executed);
        levelsAt[index] = levels.clone();
    }

    private double[] levelsOf(long cycle) {
        int index = ringIndex(cycle);
        return cycleAt[index] == cycle ? levelsAt[index] : null;
    }

    /**
     * Writes the history token at {@code lag} before {@code cycle} (lag 1 = the previous cycle): the act taken at cycle - lag into
     * {@code actions[actionOffset]} and the drive change h(cycle - lag + 1) - h(cycle - lag) into {@code driveChanges[driveOffset..]};
     * act -1 (and the drive changes left untouched, zero) where the record does not reach.
     */
    public void token(long cycle, int lag, double[] levelsNow, long[] actions, int actionOffset, float[] driveChanges, int driveOffset) {
        double[] levelsBefore = levelsOf(cycle - lag);
        double[] levelsAfter = lag == 1 ? levelsNow : levelsOf(cycle - lag + 1);
        if (levelsBefore == null || levelsAfter == null) {
            actions[actionOffset] = -1;
            return;
        }
        actions[actionOffset] = actionAt[ringIndex(cycle - lag)];
        for (int drive = 0; drive < SceneEncoding.DRIVES; drive++) {
            driveChanges[driveOffset + drive] = (float) (levelsAfter[drive] - levelsBefore[drive]);
        }
    }
}
