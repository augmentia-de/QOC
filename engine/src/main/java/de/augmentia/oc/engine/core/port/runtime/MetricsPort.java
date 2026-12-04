package de.augmentia.oc.engine.core.port.runtime;

import java.util.Map;

/**
 * Minimal operational metrics port. The engine records counters and
 * observations; the host decides whether they are exported to Micrometer,
 * OpenTelemetry, logs or nowhere.
 */
public interface MetricsPort {

    void count(String name, long delta, Map<String, String> tags);

    void observe(String name, long value, Map<String, String> tags);

    /** Snapshot for the local HTTP endpoint; adapters may return an empty map. */
    Map<String, Long> snapshot();

    default void count(String name) {
        count(name, 1, Map.of());
    }

    default void count(String name, Map<String, String> tags) {
        count(name, 1, tags);
    }

    default void observe(String name, long value) {
        observe(name, value, Map.of());
    }
}
