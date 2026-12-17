package br.cefetmg.lsi.l2l.cluster;

import akka.actor.*;
import akka.cluster.Cluster;
import akka.cluster.ClusterEvent.*;
import static akka.cluster.ClusterEvent.initialStateAsEvents;
import akka.cluster.Member;
import akka.japi.pf.ReceiveBuilder;
import br.cefetmg.lsi.l2l.cluster.settings.Simulation;
import br.cefetmg.lsi.l2l.common.QuadTree;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.physics.*;
import br.cefetmg.lsi.l2l.stimuli.*;
import br.cefetmg.lsi.l2l.web.GeometrySourceProvider;
import org.newdawn.slick.geom.Rectangle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Created by felipe on 06/01/17.
 */
public class CollisionDetectorActor extends AbstractActor implements Registrable {
    private final Cluster cluster = Cluster.get(context().system());

    private final Logger logger = Logger.getLogger(CollisionDetectorActor.class.getName());

    private GeometrySourceProvider geometrySourceProvider;

    private Map<SequentialId, CreatureGeometry> creatureAttrs;
    private Map<SequentialId, ObjectGeometry> objectAttrs;

    private QuadTree<ObjectGeometry> collisionTree;

    private Simulation settings;

    /** Issue #141 debugging log: one DetectorReport per creature query, only with transitionLoggingEnabled. */
    private final boolean perceptionQueryLogEnabled;

    public CollisionDetectorActor(Simulation settings, GeometrySourceProvider geometrySourceProvider) {
        creatureAttrs = new HashMap<>();
        objectAttrs = new HashMap<>();
        collisionTree = new QuadTree<>(new Rectangle(0, 0, settings.getWorldBoundaries().x, settings.getWorldBoundaries().y));
        this.settings = settings;
        this.perceptionQueryLogEnabled = settings.getLearningSettings() != null
                && settings.getLearningSettings().isTransitionLoggingEnabled();
        this.geometrySourceProvider = geometrySourceProvider;
    }

    @Override
    public void preStart() throws Exception {
        super.preStart();
        // See Holder.preStart()'s comment on the same call shape — the plain
        // 2-arg subscribe() defaults to InitialStateAsSnapshot, silently
        // missing an already-Up manager instead of delivering the MemberUp
        // event handleNewMember() depends on to register with it.
        cluster.subscribe(self(), initialStateAsEvents(), MemberUp.class);
    }

    @Override
    public void postStop() throws Exception {
        super.postStop();
        cluster.unsubscribe(self());
        logger.info("Collision detector stopped");
    }

    @Override
    public Receive createReceive() {
        return ReceiveBuilder.create()
                .match(CreaturePositioningAttr.class, attr -> {
                    CreatureGeometry geometry = new CreatureGeometry(attr);
                    creatureAttrs.put(attr.creatureId, geometry);
                    checkCreatureCollisions(geometry, attr);
                    geometrySourceProvider.updateCreature(geometry);
                })
                .match(WorldObjectPositioningAttr.class, attr -> {
                    logger.fine("Received a world object positioning attribute update");

                    ObjectGeometry geometry = new ObjectGeometry(attr);
                    objectAttrs.put(attr.id, geometry);
                    collisionTree.insert(geometry);
                    geometrySourceProvider.updateObject(geometry);
                })
                .match(SequentialId.class, id -> {
                    logger.fine("A world object or creature (" + id + ") was removed");

                    if(objectAttrs.containsKey(id)) {
                        ObjectGeometry geometry = objectAttrs.remove(id);
                        collisionTree.remove(geometry);
                        geometrySourceProvider.removeObject(id);
                    }
                    else {
                        creatureAttrs.remove(id);
                    }
                })
                .match(MemberUp.class, memberUp -> {
                    handleNewMember(memberUp.member());
                })
                .match(Finish.class, finish -> {
                    logger.info("Got stop order from  master");
                    context().stop(self());

                    context().system().terminate();
                })
                .build();
    }


    @Override
    public void handleNewMember(Member member) {
        if(member.hasRole("manager")) {
            context().actorSelection(member.address() + "/user/manager")
                    .tell(new Register("collisionDetector"), self());
            logger.info("Registering to manager");
        }
    }


    private void checkCreatureCollisions(CreatureGeometry geom, CreaturePositioningAttr attr) {
        try {
            if (geom.creatureRef.isTerminated()) {
                return;
            }
            long time = System.currentTimeMillis();

            List<ObjectGeometry> possibleObjectsCollision = collisionTree.query(geom.getBoundingBox());
            List<String> reportedSeen = new ArrayList<>();
            List<String> reportedSmelt = new ArrayList<>();

            possibleObjectsCollision.forEach(obj -> {
                if (geom.body.intersects(obj.shape)) {
                    geom.bodyRef.tell(new TouchStimulus(obj.id, null, obj.type), ActorRef.noSender());
                }
                if (geom.visionField.intersects(obj.shape)) {
                    geom.eyeRef.tell(new LuminousStimulus(obj.id, null, obj.type, obj.point), ActorRef.noSender());
                    reportedSeen.add(DetectorReport.objectId(obj.id));
                }
                if (geom.mouth.intersects(obj.shape)) {
                    geom.mouthRef.tell(new MechanicalStimulus(obj.id, null, obj.type), ActorRef.noSender());
                }
                if (geom.olfactoryField.intersects(obj.shape)) {
                    geom.noseRef.tell(new SmellStimulus(obj.id, null, obj.type, obj.point), ActorRef.noSender());
                    reportedSmelt.add(DetectorReport.objectId(obj.id));
                }
            });
            if (perceptionQueryLogEnabled) {
                geom.eyeRef.tell(reportOf(geom, attr, reportedSeen, reportedSmelt), ActorRef.noSender());
            }
            logger.fine("Elapsed time: %d".formatted(System.currentTimeMillis() - time));
        } catch (Exception ex) {
            logger.log(Level.WARNING, ex.getMessage(), ex);
        }
    }

    /**
     * Issue #141 debugging log: the query as the detector used it, the ids it reported, and, over every object in the
     * world, the ids whose body overlaps the vision sector or the smell disk ({@link PerceptionSector}). Logging only.
     */
    private DetectorReport reportOf(CreatureGeometry geom, CreaturePositioningAttr attr,
                                    List<String> reportedSeen, List<String> reportedSmelt) {
        PerceptionSector cone = PerceptionSector.of(geom.visionField);
        PerceptionSector smellDisk = PerceptionSector.disk(geom.olfactoryField);
        List<String> bodyInCone = new ArrayList<>();
        List<String> bodyInSmellDisk = new ArrayList<>();
        for (ObjectGeometry object : objectAttrs.values()) {
            if (object.shape == null) continue;
            if (cone.overlaps(object.shape)) bodyInCone.add(DetectorReport.objectId(object.id));
            if (smellDisk.overlaps(object.shape)) bodyInSmellDisk.add(DetectorReport.objectId(object.id));
        }
        return new DetectorReport(attr.creatureId, attr.queryTick, attr.decisionCycle, attr.position.x, attr.position.y,
                attr.visionFieldPosition, attr.visionFieldOpening, attr.olfactoryFieldRadius,
                reportedSeen, reportedSmelt, bodyInCone, bodyInSmellDisk);
    }
}
