package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryRetirement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared state for multiple in-memory memory-store instances in the same JVM.
 *
 * <p>This is useful for tests, embedded multi-session hosts and local forks
 * that must observe each other's facts and version. It does not make facts
 * available across processes; use the SQL backend for that.</p>
 */
public final class MemoryStoreState {

    final Map<String, Fact> facts = new ConcurrentHashMap<>();
    final List<MemoryRetirement> retirements =
            java.util.Collections.synchronizedList(new ArrayList<>());
    final List<Change> changes =
            java.util.Collections.synchronizedList(new ArrayList<>());
    final AtomicLong version = new AtomicLong(0);

    private static final java.util.concurrent.ConcurrentHashMap<String, MemoryStoreState> SHARED =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static MemoryStoreState create() {
        return new MemoryStoreState();
    }

    /**
     * Returns a JVM-wide state for the given namespace. Multiple embedded
     * engine instances that use the same namespace share facts and version.
     * A restart or another process starts empty; use SQL for durable/shared
     * storage.
     */
    public static MemoryStoreState shared(String namespace) {
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("namespace must not be blank");
        }
        return SHARED.computeIfAbsent(namespace.trim(), ignored -> new MemoryStoreState());
    }

    public long version() {
        return version.get();
    }

    /** Internal change history entry. */
    record Change(Fact fact, java.time.Instant changedAt) {
    }
}
