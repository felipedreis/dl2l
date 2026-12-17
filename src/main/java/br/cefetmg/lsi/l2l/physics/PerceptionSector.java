package br.cefetmg.lsi.l2l.physics;

import org.newdawn.slick.geom.Circle;
import org.newdawn.slick.geom.Rectangle;
import org.newdawn.slick.geom.Shape;

/**
 * A closed circular sector in world coordinates: the region within {@code radius} of the apex whose bearing
 * ({@code atan2(dy, dx)}, degrees) lies within half the {@code opening} of {@code gazeDegrees}. An opening of
 * {@value #FULL_TURN_DEGREES} or more is the whole disk. Issue #141: the analytic field of a sense, tested for
 * overlap with an object's body (its circle or its polygon), instead of slick's edge-crossing {@code intersects}.
 */
public record PerceptionSector(double apexX, double apexY, double radius, double gazeDegrees, double openingDegrees) {

    public static final double FULL_TURN_DEGREES = 360;
    private static final double RIGHT_ANGLE_DEGREES = 90;
    private static final double HALF_TURN_DEGREES = 180;

    /**
     * The sector an {@link Arc} stands for. An Arc is drawn with y flipped ({@code cy - R sin}), so its angles
     * are the negated world bearings: the gaze is {@code -(startAngle + opening / 2)}.
     */
    public static PerceptionSector of(Arc arc) {
        return new PerceptionSector(arc.centerX, arc.centerY, arc.radius,
                -(arc.startAngle + arc.arcOpening / 2.0), arc.arcOpening);
    }

    /** The whole disk of a circle (the smell field). */
    public static PerceptionSector disk(Circle circle) {
        return new PerceptionSector(circle.getCenterX(), circle.getCenterY(), circle.getRadius(), 0, FULL_TURN_DEGREES);
    }

    public boolean isFullDisk() {
        return openingDegrees >= FULL_TURN_DEGREES;
    }

    public boolean containsPoint(double x, double y) {
        double distance = Math.hypot(x - apexX, y - apexY);
        if (distance > radius) return false;
        return distance == 0 || bearingInSpan(x, y);
    }

    /** Whether any part of the shape overlaps the sector: a {@link Circle} exactly, any other shape as its polygon. */
    public boolean overlaps(Shape shape) {
        if (shape instanceof Circle circle) {
            return overlapsCircle(circle.getCenterX(), circle.getCenterY(), circle.getRadius());
        }
        return overlapsPolygon(shape.getPoints());
    }

    public boolean overlapsCircle(double centerX, double centerY, double circleRadius) {
        return distanceTo(centerX, centerY) <= circleRadius;
    }

    /**
     * Whether a closed polygon ({@code x0, y0, x1, y1, ...}) overlaps the sector. Two closed regions overlap when
     * one holds a point of the other or their boundaries cross: a vertex in the sector, the apex in the polygon,
     * or a polygon edge crossing a radius or the arc.
     */
    public boolean overlapsPolygon(double[] vertices) {
        int vertexCount = vertices.length / 2;
        for (int index = 0; index < vertexCount; index++) {
            if (containsPoint(vertices[2 * index], vertices[2 * index + 1])) return true;
        }
        if (polygonContains(vertices, apexX, apexY)) return true;
        for (int index = 0; index < vertexCount; index++) {
            int next = (index + 1) % vertexCount;
            if (edgeCrossesBoundary(vertices[2 * index], vertices[2 * index + 1], vertices[2 * next], vertices[2 * next + 1])) {
                return true;
            }
        }
        return false;
    }

    /** Euclidean distance from a point to the sector, 0 inside. */
    public double distanceTo(double x, double y) {
        if (containsPoint(x, y)) return 0;
        double distanceToApex = Math.hypot(x - apexX, y - apexY);
        double nearest = bearingInSpan(x, y) ? distanceToApex - radius : Double.POSITIVE_INFINITY;
        if (!isFullDisk()) {
            nearest = Math.min(nearest, distanceToSegment(x, y, apexX, apexY, edgeEndX(-1), edgeEndY(-1)));
            nearest = Math.min(nearest, distanceToSegment(x, y, apexX, apexY, edgeEndX(1), edgeEndY(1)));
        }
        return nearest;
    }

    /** The smallest axis-aligned rectangle holding the sector: the apex, both arc ends and every axis direction in the span. */
    public Rectangle boundingBox() {
        double minX = apexX, maxX = apexX, minY = apexY, maxY = apexY;
        if (isFullDisk()) {
            return new Rectangle(apexX - radius, apexY - radius, 2 * radius, 2 * radius);
        }
        for (int side = -1; side <= 1; side += 2) {
            minX = Math.min(minX, edgeEndX(side));
            maxX = Math.max(maxX, edgeEndX(side));
            minY = Math.min(minY, edgeEndY(side));
            maxY = Math.max(maxY, edgeEndY(side));
        }
        for (double axis = 0; axis < FULL_TURN_DEGREES; axis += RIGHT_ANGLE_DEGREES) {
            if (Math.abs(offsetFromGaze(axis)) <= openingDegrees / 2) {
                double axisX = apexX + radius * Math.cos(Math.toRadians(axis));
                double axisY = apexY + radius * Math.sin(Math.toRadians(axis));
                minX = Math.min(minX, axisX);
                maxX = Math.max(maxX, axisX);
                minY = Math.min(minY, axisY);
                maxY = Math.max(maxY, axisY);
            }
        }
        return new Rectangle(minX, minY, maxX - minX, maxY - minY);
    }

    // ---------------------------------------------------------------- angular helpers

    private boolean bearingInSpan(double x, double y) {
        if (isFullDisk()) return true;
        double bearing = Math.toDegrees(Math.atan2(y - apexY, x - apexX));
        return Math.abs(offsetFromGaze(bearing)) <= openingDegrees / 2;
    }

    /** Signed difference between a bearing and the gaze, in (-180, 180]. */
    private double offsetFromGaze(double bearingDegrees) {
        double offset = (bearingDegrees - gazeDegrees) % FULL_TURN_DEGREES;
        if (offset > HALF_TURN_DEGREES) offset -= FULL_TURN_DEGREES;
        if (offset <= -HALF_TURN_DEGREES) offset += FULL_TURN_DEGREES;
        return offset;
    }

    /** x of the far end of the radius on one side of the gaze ({@code side} -1 or +1). */
    private double edgeEndX(int side) {
        return apexX + radius * Math.cos(Math.toRadians(gazeDegrees + side * openingDegrees / 2));
    }

    private double edgeEndY(int side) {
        return apexY + radius * Math.sin(Math.toRadians(gazeDegrees + side * openingDegrees / 2));
    }

    // ---------------------------------------------------------------- boundary crossings

    private boolean edgeCrossesBoundary(double startX, double startY, double endX, double endY) {
        if (!isFullDisk()) {
            for (int side = -1; side <= 1; side += 2) {
                if (segmentsIntersect(startX, startY, endX, endY, apexX, apexY, edgeEndX(side), edgeEndY(side))) return true;
            }
        }
        return segmentCrossesArc(startX, startY, endX, endY);
    }

    /** Whether the segment meets the circle of the sector's radius at a point whose bearing is in the span. */
    private boolean segmentCrossesArc(double startX, double startY, double endX, double endY) {
        double directionX = endX - startX, directionY = endY - startY;
        double fromApexX = startX - apexX, fromApexY = startY - apexY;
        double quadratic = directionX * directionX + directionY * directionY;
        if (quadratic == 0) return false;
        double linear = 2 * (fromApexX * directionX + fromApexY * directionY);
        double constant = fromApexX * fromApexX + fromApexY * fromApexY - radius * radius;
        double discriminant = linear * linear - 4 * quadratic * constant;
        if (discriminant < 0) return false;
        double root = Math.sqrt(discriminant);
        for (double parameter : new double[]{(-linear - root) / (2 * quadratic), (-linear + root) / (2 * quadratic)}) {
            if (parameter >= 0 && parameter <= 1
                    && bearingInSpan(startX + parameter * directionX, startY + parameter * directionY)) {
                return true;
            }
        }
        return false;
    }

    private static boolean segmentsIntersect(double ax, double ay, double bx, double by,
                                             double cx, double cy, double dx, double dy) {
        double abC = cross(ax, ay, bx, by, cx, cy), abD = cross(ax, ay, bx, by, dx, dy);
        double cdA = cross(cx, cy, dx, dy, ax, ay), cdB = cross(cx, cy, dx, dy, bx, by);
        if (abC * abD < 0 && cdA * cdB < 0) return true;
        return (abC == 0 && onSegment(ax, ay, bx, by, cx, cy)) || (abD == 0 && onSegment(ax, ay, bx, by, dx, dy))
                || (cdA == 0 && onSegment(cx, cy, dx, dy, ax, ay)) || (cdB == 0 && onSegment(cx, cy, dx, dy, bx, by));
    }

    /** z of (b - a) x (p - a): its sign tells on which side of the line a-b the point p lies. */
    private static double cross(double ax, double ay, double bx, double by, double px, double py) {
        return (bx - ax) * (py - ay) - (by - ay) * (px - ax);
    }

    private static boolean onSegment(double ax, double ay, double bx, double by, double px, double py) {
        return px >= Math.min(ax, bx) && px <= Math.max(ax, bx) && py >= Math.min(ay, by) && py <= Math.max(ay, by);
    }

    private static double distanceToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double segmentX = bx - ax, segmentY = by - ay;
        double lengthSquared = segmentX * segmentX + segmentY * segmentY;
        double along = lengthSquared == 0 ? 0 : ((px - ax) * segmentX + (py - ay) * segmentY) / lengthSquared;
        along = Math.max(0, Math.min(1, along));
        return Math.hypot(px - (ax + along * segmentX), py - (ay + along * segmentY));
    }

    /** Even-odd ray casting. */
    private static boolean polygonContains(double[] vertices, double x, double y) {
        boolean inside = false;
        int vertexCount = vertices.length / 2;
        for (int index = 0, previous = vertexCount - 1; index < vertexCount; previous = index++) {
            double xi = vertices[2 * index], yi = vertices[2 * index + 1];
            double xj = vertices[2 * previous], yj = vertices[2 * previous + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) {
                inside = !inside;
            }
        }
        return inside;
    }
}
