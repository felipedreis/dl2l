package br.cefetmg.lsi.l2l.physics;

import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.Point;
import br.cefetmg.lsi.l2l.common.QuadTree;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.world.FruitType;
import br.cefetmg.lsi.l2l.world.PlantType;
import br.cefetmg.lsi.l2l.world.WorldObjectType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.newdawn.slick.geom.Rectangle;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Issue #141: the detector must report every object whose body lies in the vision cone (and in the smell disk),
 * whatever the creature's heading. Each placement goes through {@link ObjectDetection#detect} with a real
 * {@link QuadTree}, i.e. the candidate query and the per-object test, and is compared with an analytic
 * point-in-sector check written here, independent of the production geometry.
 */
class ObjectDetectionTest {

    private static final double VISION_RADIUS = Constants.DEFAULT_VISION_FIELD_RADIUS;
    private static final double SMELL_RADIUS = 65;
    private static final double WORLD_SIZE = 2000;
    /** Distance from the field beyond which an object's body is clearly outside it. */
    private static final double CLEAR_MARGIN = 1.0;
    private static final double DISTANCE_STEP = 6;
    private static final double ANGLE_STEP_DEGREES = 4;
    private static final double GRID_STEP = 4;
    private static final double BOUNDARY_INSET = 1e-9;

    private static final List<Point> CREATURE_POSITIONS = List.of(new Point(400, 400), new Point(1500, 1200));
    /** The four axes, the four diagonals and two off-axis headings, in degrees of world bearing atan2(dy, dx). */
    private static final double[] GAZES_DEGREES = {0, 45, 90, 135, 180, -135, -90, -45, 17, -163};
    private static final double[] OPENINGS_DEGREES = {50, 100, 150};
    private static final List<WorldObjectType> OBJECT_TYPES =
            List.of(FruitType.RED_APPLE, FruitType.GREEN_APPLE, PlantType.CACTUS, PlantType.ALOE);

    private final SequentialId ids = new SequentialId();

    static Stream<Arguments> creatureFields() {
        List<Arguments> fields = new ArrayList<>();
        for (Point position : CREATURE_POSITIONS)
            for (double gaze : GAZES_DEGREES)
                for (double opening : OPENINGS_DEGREES)
                    fields.add(Arguments.of(position, gaze, opening));
        return fields.stream();
    }

    // ---------------------------------------------------------------- vision

    @ParameterizedTest(name = "at {0}, gaze {1} deg, opening {2} deg")
    @MethodSource("creatureFields")
    void everyObjectWhoseCentreIsInsideTheConeIsSeen(Point position, double gazeDegrees, double opening) {
        CreatureGeometry creature = creature(position, gazeDegrees, opening);
        List<String> missed = new ArrayList<>();
        for (WorldObjectType type : OBJECT_TYPES) {
            for (double distance = 0; distance <= VISION_RADIUS; distance += DISTANCE_STEP) {
                for (double offset = -opening / 2; offset <= opening / 2; offset += ANGLE_STEP_DEGREES) {
                    // A hair inside the boundary (the far arc and the two radii are sampled too), so rounding in the
                    // polar placement cannot push a boundary point out of the analytic sector.
                    Point centre = polar(position, gazeDegrees + offset * (1 - BOUNDARY_INSET),
                            Math.min(distance, VISION_RADIUS * (1 - BOUNDARY_INSET)));
                    assertTrue(analyticallyInSector(position, gazeDegrees, opening, VISION_RADIUS, centre));
                    if (!detection(creature, type, centre).seen()) {
                        missed.add(type + " at distance " + distance + ", offset " + offset);
                    }
                }
            }
        }
        assertTrue(missed.isEmpty(), missed.size() + " in-cone placements not seen, e.g. " + head(missed));
    }

    @ParameterizedTest(name = "at {0}, gaze {1} deg, opening {2} deg")
    @MethodSource("creatureFields")
    void objectsClearlyOutsideTheConeAreNotSeen(Point position, double gazeDegrees, double opening) {
        CreatureGeometry creature = creature(position, gazeDegrees, opening);
        List<String> wronglySeen = new ArrayList<>();
        for (WorldObjectType type : OBJECT_TYPES) {
            double bodyRadius = bodyRadius(type);
            for (Point centre : gridAround(position, VISION_RADIUS + 3 * bodyRadius)) {
                double gap = analyticDistanceToSector(position, gazeDegrees, opening, VISION_RADIUS, centre);
                if (gap > bodyRadius + CLEAR_MARGIN && detection(creature, type, centre).seen()) {
                    wronglySeen.add(type + " at " + centre + " (" + gap + " px from the cone)");
                }
            }
        }
        assertTrue(wronglySeen.isEmpty(), wronglySeen.size() + " placements outside the cone seen, e.g. " + head(wronglySeen));
    }

    @ParameterizedTest(name = "at {0}, gaze {1} deg, opening {2} deg")
    @MethodSource("creatureFields")
    void fruitsWhoseBodyOnlyCrossesTheConeEdgeAreSeen(Point position, double gazeDegrees, double opening) {
        CreatureGeometry creature = creature(position, gazeDegrees, opening);
        List<String> missed = new ArrayList<>();
        for (FruitType type : List.of(FruitType.RED_APPLE, FruitType.GREEN_APPLE)) {
            for (Point centre : gridAround(position, VISION_RADIUS + 2 * type.radius)) {
                double gap = analyticDistanceToSector(position, gazeDegrees, opening, VISION_RADIUS, centre);
                if (gap > 0 && gap < type.radius - CLEAR_MARGIN
                        && !detection(creature, type, centre).seen()) {
                    missed.add(type + " at " + centre + " (" + gap + " px outside, body crosses the edge)");
                }
            }
        }
        assertTrue(missed.isEmpty(), missed.size() + " edge-crossing fruits not seen, e.g. " + head(missed));
    }

    /** The y-flip of the old query box: with the gaze straight up or down the far part of the cone was never queried. */
    @Test
    void farObjectsStraightUpAndDownTheGazeAreSeen() {
        Point position = new Point(1000, 1000);
        for (double gaze : new double[]{90, -90}) {
            CreatureGeometry creature = creature(position, gaze, 50);
            Point far = polar(position, gaze, 140);
            assertTrue(detection(creature, FruitType.RED_APPLE, far).seen(),
                    "object 140 px along gaze " + gaze);
        }
    }

    // ---------------------------------------------------------------- smell

    @ParameterizedTest(name = "at {0}, gaze {1} deg, opening {2} deg")
    @MethodSource("creatureFields")
    void everyObjectWhoseCentreIsInsideTheSmellDiskIsSmelt(Point position, double gazeDegrees, double opening) {
        CreatureGeometry creature = creature(position, gazeDegrees, opening);
        List<String> missed = new ArrayList<>();
        List<String> wronglySmelt = new ArrayList<>();
        for (WorldObjectType type : OBJECT_TYPES) {
            double bodyRadius = bodyRadius(type);
            for (Point centre : gridAround(position, SMELL_RADIUS + 3 * bodyRadius)) {
                double distance = centre.distance(position);
                boolean smelt = detection(creature, type, centre).smelt();
                if (distance <= SMELL_RADIUS && !smelt) missed.add(type + " at distance " + distance);
                if (distance > SMELL_RADIUS + bodyRadius + CLEAR_MARGIN && smelt) wronglySmelt.add(type + " at distance " + distance);
            }
        }
        assertTrue(missed.isEmpty(), missed.size() + " in-disk placements not smelt, e.g. " + head(missed));
        assertTrue(wronglySmelt.isEmpty(), wronglySmelt.size() + " placements outside the disk smelt, e.g. " + head(wronglySmelt));
    }

    // ---------------------------------------------------------------- the old misses, and unchanged senses

    /** The old edge-crossing test missed this: an apple 80 px dead ahead lies wholly inside the cone, touching no edge. */
    @Test
    void anObjectInTheMiddleOfTheConeIsSeen() {
        Point position = new Point(1000, 1000);
        CreatureGeometry creature = creature(position, 0, 100);
        ObjectGeometry apple = object(FruitType.RED_APPLE, polar(position, 0, 80));
        assertFalse(creature.visionField.intersects(apple.shape), "slick's edge test (the old one) misses it");
        assertTrue(detection(creature, FruitType.RED_APPLE, polar(position, 0, 80)).seen());
    }

    /** Whatever slick's edge-crossing test (the old one) reports is still reported: the fix only adds objects. */
    @ParameterizedTest(name = "at {0}, gaze {1} deg, opening {2} deg")
    @MethodSource("creatureFields")
    void everythingTheEdgeCrossingTestReportedIsStillReported(Point position, double gazeDegrees, double opening) {
        CreatureGeometry creature = creature(position, gazeDegrees, opening);
        for (WorldObjectType type : OBJECT_TYPES) {
            for (Point centre : gridAround(position, VISION_RADIUS + 20)) {
                ObjectGeometry object = object(type, centre);
                ObjectDetection.DetectedObject detected = detection(creature, type, centre);
                if (creature.visionField.intersects(object.shape)) assertTrue(detected.seen(), type + " at " + centre);
                if (creature.olfactoryField.intersects(object.shape)) assertTrue(detected.smelt(), type + " at " + centre);
            }
        }
    }

    /** Touch (body) and mouth contact are not part of the fix: they stay slick's intersects of the body circle and the mouth arc. */
    @ParameterizedTest(name = "at {0}, gaze {1} deg, opening {2} deg")
    @MethodSource("creatureFields")
    void touchAndMouthAreSlicksIntersects(Point position, double gazeDegrees, double opening) {
        CreatureGeometry creature = creature(position, gazeDegrees, opening);
        for (WorldObjectType type : OBJECT_TYPES) {
            for (Point centre : gridAround(position, 40)) {
                ObjectGeometry object = object(type, centre);
                ObjectDetection.DetectedObject detected = detection(creature, type, centre);
                assertEquals(creature.body.intersects(object.shape), detected.touched(), type + " at " + centre);
                assertEquals(creature.mouth.intersects(object.shape), detected.mouthed(), type + " at " + centre);
            }
        }
    }

    // ---------------------------------------------------------------- analytic reference (independent of production code)

    /** Centre within the radius and within half the opening of the gaze bearing (world angle atan2(dy, dx)). */
    static boolean analyticallyInSector(Point apex, double gazeDegrees, double openingDegrees, double radius, Point point) {
        double distance = point.distance(apex);
        if (distance > radius) return false;
        if (distance == 0) return true;
        return Math.abs(angularOffsetDegrees(apex, gazeDegrees, point)) <= openingDegrees / 2;
    }

    /**
     * Distance from a point to the closed sector (0 inside). Polar reasoning for an opening up to 180 degrees:
     * within the angular span the nearest point is on the arc; beyond it, the nearest point is on the nearer
     * edge (perpendicular foot if it falls on the edge, else the apex or the edge's far end).
     */
    static double analyticDistanceToSector(Point apex, double gazeDegrees, double openingDegrees, double radius, Point point) {
        double distance = point.distance(apex);
        if (distance == 0) return 0;
        double beyondEdge = Math.abs(angularOffsetDegrees(apex, gazeDegrees, point)) - openingDegrees / 2;
        if (beyondEdge <= 0) return Math.max(0, distance - radius);
        double alongEdge = distance * Math.cos(Math.toRadians(beyondEdge));
        if (alongEdge <= 0) return distance;
        if (alongEdge >= radius) {
            double across = distance * Math.sin(Math.toRadians(beyondEdge));
            return Math.hypot(alongEdge - radius, across);
        }
        return distance * Math.sin(Math.toRadians(beyondEdge));
    }

    private static double angularOffsetDegrees(Point apex, double gazeDegrees, Point point) {
        double bearing = Math.toDegrees(Math.atan2(point.y - apex.y, point.x - apex.x));
        double offset = (bearing - gazeDegrees) % 360;
        if (offset > 180) offset -= 360;
        if (offset < -180) offset += 360;
        return offset;
    }

    // ---------------------------------------------------------------- helpers

    private CreatureGeometry creature(Point position, double gazeDegrees, double openingDegrees) {
        double gazeRadians = Math.toRadians(gazeDegrees);
        return new CreatureGeometry(new CreaturePositioningAttr(ids, ids.next(), ids.next(), ids.next(), ids.next(),
                position, Arc.startAngleFor(gazeRadians, openingDegrees), openingDegrees, SMELL_RADIUS, false, false));
    }

    private ObjectGeometry object(WorldObjectType type, Point centre) {
        return new ObjectGeometry(new WorldObjectPositioningAttr(ids.next(), centre, type));
    }

    private static QuadTree<ObjectGeometry> tree(ObjectGeometry object) {
        QuadTree<ObjectGeometry> tree = new QuadTree<>(new Rectangle(0, 0, WORLD_SIZE, WORLD_SIZE));
        tree.insert(object);
        return tree;
    }

    /** The detector's verdict on one object placed alone in the world; all senses false when it is not a candidate. */
    private ObjectDetection.DetectedObject detection(CreatureGeometry creature, WorldObjectType type, Point centre) {
        ObjectGeometry object = object(type, centre);
        ObjectDetection.DetectedObject found = only(ObjectDetection.detect(creature, tree(object)));
        return found != null ? found : new ObjectDetection.DetectedObject(object, false, false, false, false);
    }

    private static ObjectDetection.DetectedObject only(List<ObjectDetection.DetectedObject> detected) {
        assertTrue(detected.size() <= 1);
        return detected.isEmpty() ? null : detected.get(0);
    }

    private static double bodyRadius(WorldObjectType type) {
        if (type instanceof FruitType fruit) return fruit.radius;
        return ((PlantType) type).radius;
    }

    private static Point polar(Point origin, double bearingDegrees, double distance) {
        double radians = Math.toRadians(bearingDegrees);
        return new Point(origin.x + distance * Math.cos(radians), origin.y + distance * Math.sin(radians));
    }

    /** A square grid of placements around the creature, GRID_STEP px apart (offset so no point falls on an exact edge). */
    private static List<Point> gridAround(Point centre, double halfSide) {
        double step = GRID_STEP;
        List<Point> points = new ArrayList<>();
        for (double dx = -halfSide + 0.37; dx <= halfSide; dx += step)
            for (double dy = -halfSide + 0.71; dy <= halfSide; dy += step)
                points.add(new Point(centre.x + dx, centre.y + dy));
        return points;
    }

    private static String head(List<String> items) {
        return items.subList(0, Math.min(5, items.size())).toString();
    }
}
