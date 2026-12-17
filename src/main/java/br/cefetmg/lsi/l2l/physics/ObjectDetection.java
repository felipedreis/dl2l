package br.cefetmg.lsi.l2l.physics;

import br.cefetmg.lsi.l2l.common.QuadTree;

import java.util.ArrayList;
import java.util.List;

/**
 * What the collision detector reports for one creature query: the candidates whose centre lies in the creature's
 * bounding box, each with the senses it reaches. {@code CollisionDetectorActor} turns each flag into a stimulus.
 * Vision and smell report every object whose body overlaps the field (issue #141); touch and mouth are slick's
 * {@code intersects} of the body circle and the mouth arc, as before.
 */
public final class ObjectDetection {

    private ObjectDetection() {
    }

    public static List<DetectedObject> detect(CreatureGeometry creature, QuadTree<ObjectGeometry> objects) {
        List<DetectedObject> detected = new ArrayList<>();
        for (ObjectGeometry object : objects.query(creature.getBoundingBox())) {
            detected.add(new DetectedObject(object,
                    creature.body.intersects(object.shape),
                    creature.sees(object),
                    creature.mouth.intersects(object.shape),
                    creature.smells(object)));
        }
        return detected;
    }

    /** One candidate object and the senses it reaches in one detector query. */
    public record DetectedObject(ObjectGeometry object, boolean touched, boolean seen, boolean mouthed, boolean smelt) {
    }
}
