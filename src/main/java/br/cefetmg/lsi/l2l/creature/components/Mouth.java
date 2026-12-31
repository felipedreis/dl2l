package br.cefetmg.lsi.l2l.creature.components;

import br.cefetmg.lsi.l2l.cluster.settings.PainSettings;
import br.cefetmg.lsi.l2l.common.Constants;
import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusState;
import br.cefetmg.lsi.l2l.creature.bd.ChangeStimulusStateBuilder;
import br.cefetmg.lsi.l2l.creature.bd.MouthInteractionState;
import br.cefetmg.lsi.l2l.creature.bd.MouthInteractionType;
import br.cefetmg.lsi.l2l.creature.common.ActionType;
import br.cefetmg.lsi.l2l.stimuli.*;
import br.cefetmg.lsi.l2l.world.PlantType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Created by felipe on 02/01/17.
 */
public class Mouth extends CreatureComponent{

    private final PainSettings painSettings;
    // Time of the last contact for each plant id; used only when contactOncePerTouch is on. Private to this actor.
    private final Map<SequentialId, Long> lastContactNanos = new HashMap<>();
    private LongSupplier nanoClock = System::nanoTime;

    public Mouth(SequentialId id) {
        this(id, PainSettings.DEFAULTS);
    }

    public Mouth(SequentialId id, PainSettings painSettings) {
        super(id);
        this.painSettings = painSettings;
    }

    /** Number of plants whose last contact is remembered. */
    int trackedPlants() {
        return lastContactNanos.size();
    }

    /** Test seam: the time source of the touch gap. Call before the first message. */
    public void useClock(LongSupplier clock) {
        this.nanoClock = clock;
    }

    @Override
    public void onReceive(Object message) {
        List stimuli = (List) message;

        for(Object aStimuli : stimuli) {
            Stimulus stimulus = (Stimulus) aStimuli;

            if (stimulus instanceof SomaticStimulus) {
                SomaticStimulus somatic = (SomaticStimulus) stimulus;

                if(somatic.actionType == ActionType.EAT || somatic.actionType == ActionType.PLAY) {
                    DestructiveStimulus destructive = new DestructiveStimulus(id, somatic.target, nextStimulusId());
                    // Reply-to self() so the eaten object's EnergeticStimulus reaches this Mouth
                    // (otherwise the reply goes to dead letters and eating never nourishes).
                    creature.holder().tell(destructive, self());
                }

            } else if(stimulus instanceof MechanicalStimulus) {
                MechanicalStimulus mechanical = (MechanicalStimulus) stimulus;
                TouchStimulus touchStimulus = new TouchStimulus(mechanical.origin, nextStimulusId(),
                        mechanical.objectType);
                creature.sensoryCortex().tell(touchStimulus);

                if (mechanical.objectType instanceof PlantType && givesPain(mechanical)) {
                    PlantType plant = (PlantType) mechanical.objectType;
                    NociceptiveStimulus pain = new NociceptiveStimulus(
                            mechanical.origin, nextStimulusId(), plant.passivePain, null, plant);
                    creature.homeostatic().tell(pain);
                }
            } else if (stimulus instanceof NociceptiveStimulus) {
                // Active pain response from Plant (creature tried to eat the cactus).
                creature.homeostatic().tell(stimulus);
            } else if (stimulus instanceof AnalgesicStimulus) {
                // Healing response from Plant (creature ate an aloe plant).
                creature.homeostatic().tell(stimulus);
            } else if (stimulus instanceof EnergeticStimulus) {
                EnergeticStimulus energetic = (EnergeticStimulus) stimulus;
                NutritiveStimulus nutritive = new NutritiveStimulus(energetic.origin, nextStimulusId(),
                        energetic.objectType, energetic.nutritiveValue);

                creature.homeostatic().tell(nutritive);

                ChangeStimulusState change = new ChangeStimulusStateBuilder(this, id)
                        .buildOneReceivedOneEmitted(energetic, nutritive);
                MouthInteractionState mouthState = new MouthInteractionState(MouthInteractionType.EAT,
                        energetic.objectType.name(), energetic.origin, change);

                persist(change, mouthState);
            }
        }
    }

    /**
     * Whether this contact gives its passive pain. Old behaviour: every contact does. With {@code contactOncePerTouch}
     * only the first contact of a touch does. The detector replies about once per tick while the mouth overlaps a plant, so
     * without this a touch of a few ticks gives several times the pain of one contact. Every contact refreshes the time,
     * also the ones that give no pain, so a touch that goes on is never counted twice. Plants are tracked one by one: the
     * creature can move from one cactus straight to another.
     */
    private boolean givesPain(MechanicalStimulus mechanical) {
        if (!painSettings.contactOncePerTouch()) return true;
        long now = nanoClock.getAsLong();
        lastContactNanos.values().removeIf(last -> now - last > Constants.TOUCH_GAP_NANOS);
        Long previous = lastContactNanos.put(mechanical.origin, now);
        return previous == null || now - previous > Constants.TOUCH_GAP_NANOS;
    }
}
