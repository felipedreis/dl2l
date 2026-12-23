package br.cefetmg.lsi.l2l.common;

/**
 * Created by felipe on 02/01/17.
 */
public class Vector extends Point {

    public static Vector fromPolar(double angle, double module) {
        return new Vector(module * Math.cos(angle), module * Math.sin(angle));
    }

    public Vector(double componentX, double componentY) {
        super(componentX, componentY);
    }

    public Vector(double componentX, double componentY, double componentZ) {
        super(componentX, componentY, componentZ);
    }

    public double dot(Vector other) {
        return x*other.x + y*other.y + z*other.z;
    }

    public double size() {
        return distance(Point.origin);
    }
}
