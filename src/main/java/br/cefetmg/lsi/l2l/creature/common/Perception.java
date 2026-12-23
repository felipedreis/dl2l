package br.cefetmg.lsi.l2l.creature.common;

import akka.japi.Option;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.world.WorldObjectType;

import java.io.Serializable;

/**
 * Created by felipe on 13/03/17.
 */
public class Perception implements Serializable{
    public final Option<WorldObjectType> objectType;
    public final SequentialId id;
    public final double distance;
    public final double angle;
    /** The sense that produced this entry (SEEING, TOUCHING, SMELLING); null for the self entry and for entries built elsewhere. */
    public final InteractionState state;

    public Perception(WorldObjectType objectType, SequentialId id, double distance, double angle) {
        this(objectType, id, distance, angle, null);
    }

    public Perception(WorldObjectType objectType, SequentialId id, double distance, double angle, InteractionState state) {
        this.state = state;
        if (objectType != null)
            this.objectType = new Option.Some<>(objectType);
        else this.objectType = Option.none();

        this.id = id;

        this.distance = distance;
        this.angle = angle;
    }

    @Override
    public String toString() {
        return "Perception{" +
                "id=" + id +
                ", distance=" + distance +
                '}';
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof Perception)) return false;

        Perception that = (Perception) other;

        if (Double.compare(that.distance, distance) != 0) return false;
        if (Double.compare(that.angle, angle) != 0) return false;
        return id.equals(that.id);

    }

    @Override
    public int hashCode() {
        int result;
        long temp;
        result = id.hashCode();
        temp = Double.doubleToLongBits(distance);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(angle);
        result = 31 * result + (int) (temp ^ (temp >>> 32));
        return result;
    }
}
