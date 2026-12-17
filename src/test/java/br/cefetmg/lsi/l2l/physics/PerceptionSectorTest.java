package br.cefetmg.lsi.l2l.physics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.newdawn.slick.geom.Circle;
import org.newdawn.slick.geom.Rectangle;

import static org.junit.jupiter.api.Assertions.*;

/** Issue #141: the analytic sector on its own. */
class PerceptionSectorTest {

    private static final double TOLERANCE = 1e-9;

    @Test
    void containsPointsWithinRadiusAndHalfOpening() {
        PerceptionSector sector = new PerceptionSector(0, 0, 100, 90, 60);
        assertTrue(sector.containsPoint(0, 50));                     // on the gaze, y grows downward
        assertTrue(sector.containsPoint(0, 0));                      // the apex
        assertTrue(sector.containsPoint(50 * Math.cos(Math.toRadians(119)), 50 * Math.sin(Math.toRadians(119))));
        assertFalse(sector.containsPoint(50 * Math.cos(Math.toRadians(121)), 50 * Math.sin(Math.toRadians(121))));
        assertFalse(sector.containsPoint(0, -50));                   // behind
        assertFalse(sector.containsPoint(0, 100.5));                 // beyond the radius
    }

    @Test
    void gazeWrapsAroundTheHalfTurn() {
        PerceptionSector sector = new PerceptionSector(0, 0, 100, 180, 40);
        assertTrue(sector.containsPoint(-50, 10));
        assertTrue(sector.containsPoint(-50, -10));
        assertFalse(sector.containsPoint(50, 0));
    }

    @Test
    void anArcStandsForTheSectorAroundItsWorldBearing() {
        for (double bearingDegrees : new double[]{0, 45, 90, 135, 180, -135, -90, -45}) {
            double bearing = Math.toRadians(bearingDegrees);
            Arc arc = new Arc(10, 20, 150, Arc.startAngleFor(bearing, 100), 100, 10);
            PerceptionSector sector = PerceptionSector.of(arc);
            assertTrue(sector.containsPoint(10 + 100 * Math.cos(bearing), 20 + 100 * Math.sin(bearing)), "gaze " + bearingDegrees);
            assertFalse(sector.containsPoint(10 - 100 * Math.cos(bearing), 20 - 100 * Math.sin(bearing)), "gaze " + bearingDegrees);
        }
    }

    @Test
    void distanceIsZeroInsideAndMeasuredToTheNearestBoundaryOutside() {
        PerceptionSector sector = new PerceptionSector(0, 0, 100, 0, 90);
        assertEquals(0, sector.distanceTo(50, 0), TOLERANCE);
        assertEquals(20, sector.distanceTo(120, 0), TOLERANCE);                     // past the arc
        assertEquals(50 * Math.sin(Math.toRadians(45)), sector.distanceTo(0, 50), 1e-6); // beside the +45 radius
        assertEquals(10, sector.distanceTo(-10, 0), TOLERANCE);                     // behind the apex
    }

    @Test
    void diskHasNoRadii() {
        PerceptionSector disk = PerceptionSector.disk(new Circle(0, 0, 65));
        assertTrue(disk.isFullDisk());
        assertTrue(disk.containsPoint(-64, 0));
        assertEquals(5, disk.distanceTo(0, 70), TOLERANCE);
        assertTrue(disk.overlapsCircle(0, 74, 10));
        assertFalse(disk.overlapsCircle(0, 76, 10));
    }

    @Test
    void polygonInsideCrossingAndOutside() {
        PerceptionSector sector = new PerceptionSector(0, 0, 100, 0, 60);
        assertTrue(sector.overlapsPolygon(triangleAround(50, 0, 5)));     // wholly inside
        assertTrue(sector.overlapsPolygon(triangleAround(100, 0, 5)));    // straddles the arc
        assertTrue(sector.overlapsPolygon(triangleAround(0, 0, 30)));     // holds the apex
        assertFalse(sector.overlapsPolygon(triangleAround(0, 60, 5)));    // beside the cone
        assertFalse(sector.overlapsPolygon(triangleAround(120, 0, 5)));   // beyond the arc
    }

    @Test
    void polygonSpanningTheConeWithNoVertexInsideOverlaps() {
        PerceptionSector sector = new PerceptionSector(0, 0, 100, 0, 20);
        double[] wideBar = {50, -40, 52, -40, 52, 40, 50, 40};             // crosses both radii, no vertex in the cone
        assertTrue(sector.overlapsPolygon(wideBar));
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, 30, 45, 90, 135, 180, -135, -90, -45, -170})
    void boundingBoxHoldsTheWholeSector(double gaze) {
        for (double opening : new double[]{0, 50, 100, 150, 360}) {
            PerceptionSector sector = new PerceptionSector(300, 400, 150, gaze, opening);
            Rectangle box = sector.boundingBox();
            for (double offset = -opening / 2; offset <= opening / 2; offset += 1) {
                double bearing = Math.toRadians(gaze + offset);
                for (double distance = 0; distance <= 150; distance += 10) {
                    double x = 300 + distance * Math.cos(bearing), y = 400 + distance * Math.sin(bearing);
                    assertTrue(x >= box.getX() - TOLERANCE && x <= box.getMaxX() + TOLERANCE
                                    && y >= box.getY() - TOLERANCE && y <= box.getMaxY() + TOLERANCE,
                            "gaze " + gaze + " opening " + opening + " point at " + offset + " deg, " + distance + " px");
                }
            }
        }
    }

    private static double[] triangleAround(double centerX, double centerY, double circumradius) {
        double[] vertices = new double[6];
        for (int vertex = 0; vertex < 3; vertex++) {
            double angle = -Math.PI / 2 + vertex * 2 * Math.PI / 3;
            vertices[2 * vertex] = centerX + circumradius * Math.cos(angle);
            vertices[2 * vertex + 1] = centerY + circumradius * Math.sin(angle);
        }
        return vertices;
    }
}
