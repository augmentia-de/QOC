package de.augmentia.oc.engine.core.noop;

import de.augmentia.oc.engine.core.port.runtime.MetricsPort;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Process-local metrics adapter used by embedded runtimes and tests.
 */
public final class InMemoryMetrics implements MetricsPort {

    private final ConcurrentHashMap<String, LongAdder> values = new ConcurrentHashMap<>();

    @Override
    public void count(String name, long delta, Map<String, String> tags) {
        if (name == null || name.isBlank()) return;
        values.computeIfAbsent(key(name, tags), ignored -> new LongAdder()).add(delta);
    }

    @Override
    public void observe(String name, long value, Map<String, String> tags) {
        // In-memory "observe" keeps the last value; a real exporter owns histograms.
        if (name == null || name.isBlank()) return;
        values.computeIfAbsent(key(name, tags), ignored -> new LongAdder()).reset();
        values.get(key(name, tags)).add(value);
    }

    @Override
    public Map<String, Long> snapshot() {
        Map<String, Long> result = new LinkedHashMap<>();
        values.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> result.put(entry.getKey(), entry.getValue().sum()));
        return Map.copyOf(result);
    }

    private static String key(String name, Map<String, String> tags) {
        if (tags == null || tags.isEmpty()) return name;
        StringBuilder key = new StringBuilder(name);
        tags.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> key.append('{').append(entry.getKey())
                        .append('=').append(entry.getValue()).append('}'));
        return key.toString();
    }
}
