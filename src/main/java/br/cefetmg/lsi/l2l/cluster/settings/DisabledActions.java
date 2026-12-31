package br.cefetmg.lsi.l2l.cluster.settings;

import br.cefetmg.lsi.l2l.creature.common.ActionType;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The actions that are not offered to the creatures of a run ({@code simulation.disabledActions}), neither to the action
 * choice nor to the planner's imagined steps. SLEEP and WANDER cannot be disabled, so a creature always has an action.
 * Without the setting nothing is disabled.
 *
 * <p>OBSERVE is deprecated for now, together with tedium.
 *
 * @param types the disabled actions; immutable, so it is safe to share between actors
 */
public record DisabledActions(Set<ActionType> types) {

    private static final Set<ActionType> REQUIRED = Set.of(ActionType.SLEEP, ActionType.WANDER);

    public static final DisabledActions NONE = new DisabledActions(Set.of());

    public DisabledActions {
        types = Set.copyOf(types);
    }

    /**
     * @param names action names, in any case
     * @throws IllegalArgumentException on an unknown action, or on SLEEP or WANDER
     */
    public static DisabledActions of(List<String> names) {
        List<ActionType> parsed = names.stream().map(name -> ActionType.valueOf(name.toUpperCase(Locale.ROOT))).toList();
        if (parsed.stream().anyMatch(REQUIRED::contains)) {
            throw new IllegalArgumentException("simulation.disabledActions cannot include " + REQUIRED + ", got " + names);
        }
        return new DisabledActions(Set.copyOf(parsed));
    }

    public boolean contains(ActionType type) {
        return types.contains(type);
    }
}
