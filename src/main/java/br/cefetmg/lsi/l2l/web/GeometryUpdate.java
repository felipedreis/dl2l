package br.cefetmg.lsi.l2l.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import br.cefetmg.lsi.l2l.physics.CreatureGeometry;
import br.cefetmg.lsi.l2l.physics.ObjectGeometry;

public class GeometryUpdate {
    @JsonProperty("type")
    private final String type;
    @JsonProperty("id")
    private final String id;
    @JsonProperty("x")
    private final double positionX;
    @JsonProperty("y")
    private final double positionY;
    @JsonProperty("objectType")
    private final String objectType;
    @JsonProperty("angle")
    private final Double angle;

    public static GeometryUpdate fromCreature(CreatureGeometry geometry) {
        return new GeometryUpdate(
            "creature",
            geometry.id.toString(),
            geometry.getX(),
            geometry.getY(),
            null,
            geometry.visionFieldPosition
        );
    }

    public static GeometryUpdate fromObject(ObjectGeometry geometry) {
        return new GeometryUpdate(
            "object",
            geometry.id.toString(),
            geometry.getX(),
            geometry.getY(),
            geometry.type.toString(),
            null
        );
    }

    public static GeometryUpdate remove(String id) {
        return new GeometryUpdate("remove", id, 0, 0, null, null);
    }

    private GeometryUpdate(String type, String id, double positionX, double positionY, String objectType, Double angle) {
        this.type = type;
        this.id = id;
        this.positionX = positionX;
        this.positionY = positionY;
        this.objectType = objectType;
        this.angle = angle;
    }
}