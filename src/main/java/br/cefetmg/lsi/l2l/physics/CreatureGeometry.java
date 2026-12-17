package br.cefetmg.lsi.l2l.physics;

import akka.actor.ActorRef;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.ResourceLoader;
import br.cefetmg.lsi.l2l.common.SequentialId;
import org.newdawn.slick.geom.Circle;
import org.newdawn.slick.geom.Rectangle;

import java.io.Serializable;

/**
 * Created by felipe on 07/01/17.
 */
public class CreatureGeometry implements Serializable, Geometry {
    public final SequentialId id;

    public final Circle body;
    public final Circle olfactoryField;
    public final Arc mouth;
    public final Arc visionField;
    public final double visionFieldPosition;

    /** Direct ActorRefs — populated from CreaturePositioningAttr so the collision detector
     *  can route stimuli without any TypedActor remote-method calls. */
    public final ActorRef creatureRef;
    public final ActorRef bodyRef;
    public final ActorRef eyeRef;
    public final ActorRef mouthRef;
    public final ActorRef noseRef;

    public CreatureGeometry(CreaturePositioningAttr attr) {
        body = new Circle( attr.position.x,  attr.position.y,
                 attr.bodyRadius);

        olfactoryField = new Circle( attr.position.x,
                 attr.position.y,  attr.olfactoryFieldRadius);

        visionField = new Arc( attr.position.x,  attr.position.y,
                 Constants.DEFAULT_VISION_FIELD_RADIUS,
                 attr.visionFieldPosition,
                 attr.visionFieldOpening, 10);

        mouth = new Arc( attr.position.x,  attr.position.y,
                 Constants.DEFAULT_MOUTH_RADIUS,
                 // centred on the vision arc's centre line, i.e. on the heading
                 attr.visionFieldPosition + attr.visionFieldOpening / 2.0
                         - Constants.DEFAULT_MOUTH_OPENING / 2.0,
                 Constants.DEFAULT_MOUTH_OPENING, 10);
        this.id = attr.bodyId;
        this.visionFieldPosition = attr.visionFieldPosition;
        this.creatureRef = attr.creatureRef;
        this.bodyRef     = attr.bodyRef;
        this.eyeRef      = attr.eyeRef;
        this.mouthRef    = attr.mouthRef;
        this.noseRef     = attr.noseRef;
    }

    @Override
    public double getX() {
        return body.getCenterX();
    }

    @Override
    public double getY() {
        return body.getCenterY();
    }

    @Override
    public Point getPoint() {
        return new Point(body.getX(), body.getY());
    }

    /**
     * The rectangle the collision detector queries the quad tree with (the tree indexes object centres). Issue #141:
     * the exact box of the vision sector, the smell disk and the body/mouth reach together, grown by the largest
     * object radius, so every object whose body overlaps a field is a candidate whatever the gaze. (Until #141 it was
     * one of four quadrant rectangles that assumed y-up while the arc is drawn y-flipped.)
     */
    @Override
    public Rectangle getBoundingBox() {
        Rectangle cone = visionSector().boundingBox();
        double nearReach = Math.max(olfactoryField.radius, Math.max(body.radius, mouth.radius));
        double minX = Math.min(cone.getX(), body.getCenterX() - nearReach) - ObjectGeometry.LARGEST_BODY_RADIUS;
        double minY = Math.min(cone.getY(), body.getCenterY() - nearReach) - ObjectGeometry.LARGEST_BODY_RADIUS;
        double maxX = Math.max(cone.getMaxX(), body.getCenterX() + nearReach) + ObjectGeometry.LARGEST_BODY_RADIUS;
        double maxY = Math.max(cone.getMaxY(), body.getCenterY() + nearReach) + ObjectGeometry.LARGEST_BODY_RADIUS;
        return new Rectangle(minX, minY, maxX - minX, maxY - minY);
    }

    /** Issue #141: whether any part of the object's body overlaps the vision sector (docs/plans/issue-141-vision-detection.md). */
    public boolean sees(ObjectGeometry object) {
        return object.shape != null && visionSector().overlaps(object.shape);
    }

    /** Issue #141: whether any part of the object's body overlaps the smell disk. */
    public boolean smells(ObjectGeometry object) {
        return object.shape != null && PerceptionSector.disk(olfactoryField).overlaps(object.shape);
    }

    public PerceptionSector visionSector() {
        return PerceptionSector.of(visionField);
    }
}
