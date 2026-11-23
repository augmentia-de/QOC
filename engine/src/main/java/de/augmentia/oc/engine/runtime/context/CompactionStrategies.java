package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.core.contract.context.CompactionStrategy;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Discovers {@link CompactionStrategy} implementations via ServiceLoader and
 * provides the built-in strategies.
 */
public final class CompactionStrategies {

    private CompactionStrategies() {}

    /** Truncate strategy (head/tail). */
    public static final CompactionStrategy TRUNCATE = new CompactionStrategy() {
        @Override public String name() { return "truncate"; }
        @Override public String compact(String raw, java.util.Map<String, Object> opts) {
            // delegate to a simple truncation; full logic stays in workflow-runner
            int max = 4000;
            if (opts != null && opts.get("maxChars") instanceof Number n) max = n.intValue();
            if (raw == null || raw.length() <= max) return raw == null ? "" : raw;
            int head = max / 2;
            int tail = max - head;
            return raw.substring(0, head) + "\n[... omitted ...]\n" + raw.substring(raw.length() - tail);
        }
    };

    public static List<CompactionStrategy> builtIns() {
        return List.of(TRUNCATE);
    }

    public static List<CompactionStrategy> discover() {
        List<CompactionStrategy> out = new ArrayList<>(builtIns());
        try {
            for (CompactionStrategy s : ServiceLoader.load(CompactionStrategy.class)) {
                if (s != null && s.enabled()) out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static CompactionStrategy byName(String name) {
        if (name == null) return TRUNCATE;
        for (CompactionStrategy s : discover()) {
            if (name.equalsIgnoreCase(s.name())) return s;
        }
        return TRUNCATE;
    }
}