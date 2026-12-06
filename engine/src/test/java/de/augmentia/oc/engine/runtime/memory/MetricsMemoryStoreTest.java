package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.noop.InMemoryMetrics;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricsMemoryStoreTest {

    @Test
    void countsMemoryOperations() {
        InMemoryMetrics metrics = new InMemoryMetrics();
        var store = new MetricsMemoryStore(new InMemoryMemoryStore(), metrics);

        store.upsert(new Fact("f1", "Quarkus", "version", "3.40",
                Instant.now(), null, null, List.of(), 1.0, 0));
        store.query(new MemoryQuery("Quarkus", null, null, null, 10));
        store.retire("f1", "superseded", "f2", MemoryScope.global());

        assertTrue(metrics.snapshot().getOrDefault("memory.upsert", 0L) >= 1);
        assertTrue(metrics.snapshot().getOrDefault("memory.query", 0L) >= 1);
        assertTrue(metrics.snapshot().getOrDefault("memory.retire", 0L) >= 1);
    }
}
