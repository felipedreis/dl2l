package br.cefetmg.lsi.l2l.creature.ml;

/**
 * A scene model's own one-step scales: the standard deviation of each target it was trained on (written by ml/scene/export.py
 * to {@code scales.json}). A change divided by its scale is in "typical one-step changes", which makes the drives and the
 * geometry comparable. Read-only once loaded.
 *
 * @param driveChange per-drive standard deviation of the one-step drive change, in hunger, sleep, pain, tedium order
 * @param geometry    standard deviation of the one-step change of distance (in units of vision), sine and cosine
 */
public record SceneModelScales(double[] driveChange, double[] geometry) {

    /** Scale of the change of {@code drive}. */
    public double driveChange(int drive) {
        return driveChange[drive];
    }

    /** Scale of the change of distance, in the creature's distance units. */
    public double distance() {
        return geometry[0] * SceneEncoding.VISION_RANGE;
    }

    /** Scale of the change of the sine of the bearing. */
    public double sine() {
        return geometry[1];
    }

    /** Scale of the change of the cosine of the bearing. */
    public double cosine() {
        return geometry[2];
    }
}
