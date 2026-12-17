package br.cefetmg.lsi.l2l.stimuli;

import br.cefetmg.lsi.l2l.common.SequentialId;

import java.util.List;

/**
 * Issue #141 debugging log: what the collision detector did with one creature query, sent to the Eye after that
 * query's per-object stimuli, only when {@code transitionLoggingEnabled} is on. Carries no perception: the Eye
 * only persists it as a {@code perception_queries} row. Object ids are written {@code key:sequential}.
 *
 * @param queryTick         the creature's tick counter when the query was sent
 * @param decisionCycle     the creature's decision cycle when the query was sent
 * @param reportedSeen      objects the detector sent to the Eye for this query
 * @param reportedSmelt     objects the detector sent to the Nose for this query
 * @param bodyInCone        every object in the world whose body overlaps the vision sector (analytic)
 * @param bodyInSmellDisk   every object in the world whose body overlaps the smell disk (analytic)
 */
public class DetectorReport extends Stimulus {

    public final long queryTick;
    public final long decisionCycle;
    public final double positionX;
    public final double positionY;
    public final double visionStartAngle;
    public final double visionOpening;
    public final double olfactoryRadius;
    public final List<String> reportedSeen;
    public final List<String> reportedSmelt;
    public final List<String> bodyInCone;
    public final List<String> bodyInSmellDisk;

    public DetectorReport(SequentialId origin, long queryTick, long decisionCycle, double positionX, double positionY,
                          double visionStartAngle, double visionOpening, double olfactoryRadius,
                          List<String> reportedSeen, List<String> reportedSmelt,
                          List<String> bodyInCone, List<String> bodyInSmellDisk) {
        super(origin, null);
        this.queryTick = queryTick;
        this.decisionCycle = decisionCycle;
        this.positionX = positionX;
        this.positionY = positionY;
        this.visionStartAngle = visionStartAngle;
        this.visionOpening = visionOpening;
        this.olfactoryRadius = olfactoryRadius;
        this.reportedSeen = List.copyOf(reportedSeen);
        this.reportedSmelt = List.copyOf(reportedSmelt);
        this.bodyInCone = List.copyOf(bodyInCone);
        this.bodyInSmellDisk = List.copyOf(bodyInSmellDisk);
    }

    /** The id as the log writes it. */
    public static String objectId(SequentialId id) {
        return id.key + ":" + id.sequential;
    }
}
