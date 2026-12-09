package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.port.runtime.MetricsPort;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Process-local operational counters exposed at /api/metrics. */
@ApplicationScoped
public class EngineMetrics implements MetricsPort {

    private final AtomicLong prompts = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong busy = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong cancelled = new AtomicLong();
    private final AtomicLong toolCalls = new AtomicLong();
    private final AtomicLong compactions = new AtomicLong();
    private final ConcurrentHashMap<String, LongAdder> engineValues = new ConcurrentHashMap<>();

    @Inject
    MeterRegistry meterRegistry;

    private void increment(String name, long delta) {
        if (meterRegistry == null || delta == 0) return;
        meterRegistry.counter("qoc." + name).increment(delta);
    }

    public void promptStarted() { prompts.incrementAndGet(); increment("prompts", 1); }
    public void promptCompleted() { completed.incrementAndGet(); increment("completed", 1); }
    public void promptBusy() { busy.incrementAndGet(); increment("busy", 1); }
    public void promptFailed() { failed.incrementAndGet(); increment("failed", 1); }
    public void promptCancelled() { cancelled.incrementAndGet(); increment("cancelled", 1); }
    public void toolCalls(int count) { toolCalls.addAndGet(count); increment("toolCalls", count); }
    public void compaction() { compactions.incrementAndGet(); increment("compactions", 1); }

    @Override
    public void count(String name, long delta, Map<String, String> tags) {
        if (name == null || name.isBlank()) return;
        engineValues.computeIfAbsent(key(name, tags), ignored -> new LongAdder()).add(delta);
        increment(name, delta);
    }

    @Override
    public void observe(String name, long value, Map<String, String> tags) {
        if (name == null || name.isBlank()) return;
        LongAdder adder = engineValues.computeIfAbsent(key(name, tags), ignored -> new LongAdder());
        adder.reset();
        adder.add(value);
        if (meterRegistry != null) {
            meterRegistry.summary("qoc." + name).record(value);
        }
    }

    @Override
    public Map<String, Long> snapshot() {
        Map<String, Long> values = new LinkedHashMap<>();
        values.put("prompts", prompts.get());
        values.put("completed", completed.get());
        values.put("busy", busy.get());
        values.put("failed", failed.get());
        values.put("cancelled", cancelled.get());
        values.put("toolCalls", toolCalls.get());
        values.put("compactions", compactions.get());
        engineValues.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> values.put(entry.getKey(), entry.getValue().sum()));
        return Map.copyOf(values);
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
