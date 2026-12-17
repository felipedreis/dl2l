package br.cefetmg.lsi.l2l.creature.bd;

import br.cefetmg.lsi.l2l.creature.arbiter.EpisodicEngram;

import java.util.UUID;

/**
 * Issue #111: one episodic engram, as written when its episode closed. Rows are immutable. {@code k} is the retrieval
 * key ({@code EngramKeyEncoder.KEY_DIM} entries), {@code h} and {@code g} the drive levels at decision time and the
 * discounted return, in {@code FocusTracker.DRIVES} order.
 */
public class EpisodicEngramState implements PersistenceState {

    private final UUID id = UUID.randomUUID();

    private long creatureKey;
    private long seq;
    private long timeMs;
    private long episodeId;
    private String drive;
    private String closeType;
    private long stepCycle;
    private long stepsToOutcome;
    private String action;
    private String objectType;
    private double[] driveLevels;
    private double[] driveReturns;
    private double bootstrapTerm;
    private double[] engramKey;

    public EpisodicEngramState() { }

    public EpisodicEngramState(long creatureKey, long seq, long timeMs, EpisodicEngram engram) {
        this.creatureKey = creatureKey;
        this.seq = seq;
        this.timeMs = timeMs;
        this.episodeId = engram.episodeId();
        this.drive = engram.drive();
        this.closeType = engram.closeType().name();
        this.stepCycle = engram.stepCycle();
        this.stepsToOutcome = engram.stepsToOutcome();
        this.action = engram.action().name();
        this.objectType = engram.objectType();
        this.driveLevels = engram.driveLevels();
        this.driveReturns = engram.driveReturns();
        this.bootstrapTerm = engram.bootstrapTerm();
        this.engramKey = engram.key();
    }

    public UUID getId() { return id; }
    public long getCreatureKey() { return creatureKey; }
    public long getSeq() { return seq; }
    public long getTimeMs() { return timeMs; }
    public long getEpisodeId() { return episodeId; }
    public String getDrive() { return drive; }
    public String getCloseType() { return closeType; }
    public long getStepCycle() { return stepCycle; }
    public long getStepsToOutcome() { return stepsToOutcome; }
    public String getAction() { return action; }
    public String getObjectType() { return objectType; }
    public double getH(int drive) { return driveLevels[drive]; }
    public double getG(int drive) { return driveReturns[drive]; }
    public double getBootstrapTerm() { return bootstrapTerm; }
    public double getK(int index) { return engramKey[index]; }
}
