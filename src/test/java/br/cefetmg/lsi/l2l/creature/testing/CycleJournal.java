package br.cefetmg.lsi.l2l.creature.testing;

import br.cefetmg.lsi.l2l.creature.ComponentRef;
import br.cefetmg.lsi.l2l.creature.memory.MemorySystem;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One interleaved record of everything a creature's components send to the effector cortex, homeostatic regulation,
 * memory consolidator, valuation and BD (one line per message, so batch boundaries show) and call on the memory system.
 * Values are written field by field; random ids, wall-clock times and measured latencies are left out.
 */
final class CycleJournal {

    private static final Set<String> CLOCK_FIELDS = Set.of(
            "time", "timeMs", "inferenceDurationMs", "planMs", "receivedAt", "startedAt", "bornTime", "deadTime");

    private final List<String> lines = new ArrayList<>();

    List<String> lines() {
        return lines;
    }

    void note(String line) {
        lines.add(line);
    }

    ComponentRef tap(String target, ComponentRef downstream) {
        return message -> {
            lines.add(target + " <- " + dump(message));
            downstream.tell(message);
        };
    }

    MemorySystem tap(MemorySystem downstream) {
        return (MemorySystem) Proxy.newProxyInstance(MemorySystem.class.getClassLoader(), new Class<?>[] {MemorySystem.class},
                (proxy, method, arguments) -> {
                    lines.add("memory." + method.getName() + dump(arguments == null ? new Object[0] : arguments));
                    try {
                        return method.invoke(downstream, arguments);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }

    static String dump(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out, new ArrayList<>());
        return out.toString();
    }

    private static void write(Object value, StringBuilder out, List<Object> open) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof Double || value instanceof Float) {
            out.append(String.format(Locale.ROOT, "%.10g", ((Number) value).doubleValue()));
        } else if (value instanceof Number || value instanceof Boolean || value instanceof String || value instanceof Enum<?>) {
            out.append(value);
        } else if (value instanceof UUID) {
            out.append("uuid");
        } else if (value.getClass().isArray()) {
            writeAll(arrayItems(value), out, open);
        } else if (value instanceof Map<?, ?> map) {
            writeAll(map.entrySet().stream().map(entry -> dump(entry.getKey()) + "=" + dump(entry.getValue())).sorted().toList(), out, open);
        } else if (value instanceof Set<?> set) {
            writeAll(set.stream().map(CycleJournal::dump).sorted().toList(), out, open);
        } else if (value instanceof Iterable<?> items) {
            List<Object> copy = new ArrayList<>();
            items.forEach(copy::add);
            writeAll(copy, out, open);
        } else if (value instanceof ComponentRef) {
            out.append("ref");
        } else if (value.getClass().getName().startsWith("br.cefetmg")) {
            writeFields(value, out, open);
        } else {
            out.append(value.getClass().getSimpleName());
        }
    }

    private static List<Object> arrayItems(Object array) {
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < Array.getLength(array); i++) items.add(Array.get(array, i));
        return items;
    }

    private static void writeAll(Collection<?> items, StringBuilder out, List<Object> open) {
        out.append('[');
        for (Object item : items) {
            write(item, out, open);
            out.append(',');
        }
        out.append(']');
    }

    private static void writeFields(Object value, StringBuilder out, List<Object> open) {
        if (open.stream().anyMatch(seen -> seen == value)) {
            out.append("<cycle>");
            return;
        }
        open.add(value);
        out.append(value.getClass().getSimpleName()).append('{');
        for (Class<?> type = value.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            Field[] fields = type.getDeclaredFields();
            Arrays.sort(fields, Comparator.comparing(Field::getName));
            for (Field field : fields) {
                if (Modifier.isStatic(field.getModifiers()) || CLOCK_FIELDS.contains(field.getName())
                        || field.getType() == UUID.class) continue;
                out.append(field.getName()).append('=');
                try {
                    field.setAccessible(true);
                    write(field.get(value), out, open);
                } catch (IllegalAccessException failure) {
                    throw new IllegalStateException(failure);
                }
                out.append(';');
            }
        }
        out.append('}');
        open.remove(open.size() - 1);
    }
}
