package br.cefetmg.lsi.l2l.common;

import java.io.Serializable;
import java.util.Objects;

/**
 * Created by felipe on 02/01/17.
 */
public class Point implements Serializable {

    public static Point origin = new Point(0, 0, 0);

    public final double x;
    public final double y;
    public final double z;


    public Point(double x, double y) {
        this.x = x;
        this.y = y;
        this.z = 0.;
    }

    public Point(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public double distance(Point other) {

        return Math.sqrt(
                Math.pow(x - other.x, 2) +
                Math.pow(y - other.y, 2) +
                Math.pow(z - other.z, 2));
    }

    public Point move(Vector offset) {
        return new Point(x + offset.x, y + offset.y, z + offset.z);
    }

    /**
     * return the angle between two points in the xy plane
     * @param other the second point
     * @return the angle between current point and p in radians
     */
    public double angleAlpha(Point other) {
        return Math.atan2(other.y - y, other.x - x);
    }

    @Override
    public boolean equals(Object object) {
        if (object == null || getClass() != object.getClass()) return false;
        Point point = (Point) object;
        return Double.compare(x, point.x) == 0 && Double.compare(y, point.y) == 0 && Double.compare(z, point.z) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(x, y, z);
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ")";
    }
}
