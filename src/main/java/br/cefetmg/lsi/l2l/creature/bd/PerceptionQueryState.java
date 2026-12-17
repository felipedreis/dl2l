package br.cefetmg.lsi.l2l.creature.bd;

import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.stimuli.DetectorReport;

import java.util.UUID;

/**
 * Issue #141 debugging log: one collision-detector query of a creature (one per tick) and its outcome. The id lists
 * are comma-separated {@code key:sequential} object ids. {@code eyeOpen} is the Eye's rule (opening at least
 * {@link Constants#MIN_VISION_FIELD_OPENING}); the gaze bearing is the world bearing in degrees the vision arc is
 * centred on. Rows are immutable. Written only with {@code transitionLoggingEnabled}.
 */
public class PerceptionQueryState implements PersistenceState {

    private final UUID id = UUID.randomUUID();

    private final long creatureKey;
    private final long receivedAt;
    private final DetectorReport report;

    public PerceptionQueryState(long creatureKey, long receivedAt, DetectorReport report) {
        this.creatureKey = creatureKey;
        this.receivedAt = receivedAt;
        this.report = report;
    }

    public UUID getId() { return id; }
    public long getCreatureKey() { return creatureKey; }
    public long getReceivedAt() { return receivedAt; }
    public long getQueryTick() { return report.queryTick; }
    public long getDecisionCycle() { return report.decisionCycle; }
    public double getPositionX() { return report.positionX; }
    public double getPositionY() { return report.positionY; }
    public double getGazeDegrees() { return Math.IEEEremainder(-(report.visionStartAngle + report.visionOpening / 2.0), 360); }
    public double getOpening() { return report.visionOpening; }
    public boolean isEyeOpen() { return report.visionOpening >= Constants.MIN_VISION_FIELD_OPENING; }
    public double getOlfactoryRadius() { return report.olfactoryRadius; }
    public String getReportedSeen() { return String.join(",", report.reportedSeen); }
    public String getReportedSmelt() { return String.join(",", report.reportedSmelt); }
    public String getBodyInCone() { return String.join(",", report.bodyInCone); }
    public String getBodyInSmellDisk() { return String.join(",", report.bodyInSmellDisk); }
}
