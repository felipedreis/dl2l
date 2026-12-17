package br.cefetmg.lsi.l2l.physics;

import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;
import org.newdawn.slick.geom.Circle;
import org.newdawn.slick.geom.Rectangle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

public class CreatureGeometryTest {

    SequentialId sequentialId = new SequentialId();

    /**
     * Issue #96: the creature steers by an absolute world bearing in radians (Point.angleAlpha
     * == atan2(dy, dx), see FullAppraisal.produceCortical) and that value is what reaches
     * CreaturePositioningAttr.visionFieldPosition. A fruit dead ahead of the heading, well
     * inside mouth radius, must be inside the mouth arc whatever the heading.
     */
    @ParameterizedTest
    @ValueSource(doubles = {0.0, 1.0, 1.5707963, 3.0, -1.0, -1.5707963, -3.0})
    public void mouthContainsFruitDeadAheadOfRadianBearing(double bearingRad) {
        Point creature = new Point(500, 500);
        double ahead = 12;
        Circle fruit = new Circle((float) (creature.x + ahead * Math.cos(bearingRad)),
                (float) (creature.y + ahead * Math.sin(bearingRad)), 8);

        CreatureGeometry geometry = new CreatureGeometry(new CreaturePositioningAttr(sequentialId,
                sequentialId.next(), sequentialId.next(), sequentialId.next(), sequentialId.next(),
                creature, Arc.startAngleFor(bearingRad, 50), 50, 65, false, false));

        assertTrue(geometry.mouth.intersects(fruit),
                "fruit 12 units ahead of bearing " + bearingRad + " rad is outside the mouth arc");
    }

    /**
     * Issue #141: the box the quad tree is queried with holds the centre of every object whose body can reach the
     * vision cone or the smell disk: the whole cone and disk, grown by the largest object radius, for every gaze
     * (the old quadrant boxes assumed y-up and left out the far half of the cone when the gaze was vertical).
     */
    @ParameterizedTest
    @ValueSource(doubles = {0, 30, 45, 90, 135, 180, -135, -90, -45, -100})
    public void boundingBoxHoldsTheConeAndSmellDiskGrownByTheLargestObject(double gazeDegrees) {
        double largestObjectRadius = FruitType.GREEN_APPLE.radius;
        Point creature = new Point(500, 500);
        for (double opening : new double[]{0, 50, 100, 150}) {
            CreatureGeometry geometry = new CreatureGeometry(new CreaturePositioningAttr(sequentialId,
                    sequentialId.next(), sequentialId.next(), sequentialId.next(), sequentialId.next(),
                    creature, Arc.startAngleFor(Math.toRadians(gazeDegrees), opening), opening, 65, false, false));
            Rectangle box = geometry.getBoundingBox();
            for (double offset = -opening / 2; offset <= opening / 2; offset += 2) {
                double bearing = Math.toRadians(gazeDegrees + offset);
                double reach = Constants.DEFAULT_VISION_FIELD_RADIUS + largestObjectRadius;
                assertInside(box, creature.x + reach * Math.cos(bearing), creature.y + reach * Math.sin(bearing),
                        "cone tip at gaze " + gazeDegrees + " offset " + offset + " opening " + opening);
            }
            for (double bearing = 0; bearing < 2 * Math.PI; bearing += 0.05) {
                double reach = 65 + largestObjectRadius;
                assertInside(box, creature.x + reach * Math.cos(bearing), creature.y + reach * Math.sin(bearing),
                        "smell disk at bearing " + bearing);
            }
        }
    }

    private static void assertInside(Rectangle box, double x, double y, String what) {
        double tolerance = 1e-6;
        assertTrue(x >= box.getX() - tolerance && x <= box.getMaxX() + tolerance
                && y >= box.getY() - tolerance && y <= box.getMaxY() + tolerance, what + " outside " + box.getX() + ","
                + box.getY() + " " + box.getWidth() + "x" + box.getHeight());
    }
}
