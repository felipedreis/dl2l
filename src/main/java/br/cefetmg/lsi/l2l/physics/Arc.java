package br.cefetmg.lsi.l2l.physics;

import org.newdawn.slick.geom.Shape;
import org.newdawn.slick.geom.Transform;

public class Arc extends Shape{

    public final double centerX;
    public final double centerY;
    public final double startAngle;
    public final double arcOpening;
    public final double radius;
    public final int segments;

    public Arc(double centerX, double centerY, double radius, double startAngle, double arcOpening, int segments){
        this.centerX = centerX;
        this.centerY = centerY;
        this.radius = radius;
        this.startAngle = startAngle;
        this.arcOpening = arcOpening;
        this.segments = segments;
    }


    /**
     * Converts a creature heading into the {@code startAngle} an arc of the given opening needs
     * to be centred on it. Creatures steer by an absolute world bearing in radians
     * ({@code atan2(dy, dx)}); an Arc takes degrees, measured with y flipped ({@code -sin}), and
     * spans {@code [start, start + opening]}. The result is normalised to {@code [0, 360)}.
     * {@link PerceptionSector#of(Arc)} turns it back into the world bearing.
     *
     * <p>An Arc does not override slick's {@code intersects}, which only detects edge crossings; vision
     * therefore tests {@link PerceptionSector} overlap instead (issue #141). The mouth arc still uses
     * {@code intersects}.
     */
    public static double startAngleFor(double bearingRadians, double openingDegrees) {
        double start = (-Math.toDegrees(bearingRadians) - openingDegrees / 2.0) % 360;
        return start < 0 ? start + 360 : start;
    }

    protected void createPoints() {

        //Inicializa o vetor pontos com o maximo de pontos que vou precisar.
        points = new double[(segments+3) * 2];


        double segmentAngle = (double) (this.arcOpening / this.segments);


        for(int i=0; i<this.segments; i++){
            double angle = (double) segmentAngle*(i+1);
            points[i*2] = (double) ((double)centerX + (double)radius*((double) Math.cos((double)(Math.toRadians(this.startAngle+angle)))));

        }

        for(int i=0; i<this.segments; i++){
            double angle = (double) segmentAngle*(i+1);
            points[(i*2)+1] = (double) ((double)centerY + (double)radius*((double) - Math.sin((double)(Math.toRadians(this.startAngle+angle)))));

        }

        double[] points2 = new double[((segments+3) * 2)];

        System.arraycopy(points, 0, points2, 4, segments * 2);

        //1
        points2[0] = centerX;
        points2[1] = centerY;


        //2
        points2[2] = (double) ((double)centerX + (double)radius*((double)Math.cos((double)(Math.toRadians(this.startAngle)))));
        points2[3] = (double) ((double)centerY + (double)radius*((double) - Math.sin((double)(Math.toRadians(this.startAngle)))));

        //Ultimo
        points2[((segments+3) * 2)-2] = (double) ((double)centerX + (double)radius*((double)Math.cos((double)(Math.toRadians(this.startAngle+this.arcOpening)))));
        points2[((segments+3) * 2)-1] = (double) ((double)centerY + (double)radius*((double) - Math.sin((double)(Math.toRadians(this.startAngle+this.arcOpening)))));

        points = points2;

    }


    @Override
    public Shape transform(Transform arg0) {
        // TODO Auto-generated method stub
        return null;
    }
}