package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BoundedMemoryStoreTest {

    @Test
    void rejectsFactsAboveMaxTier() {
        MemoryStore store = new BoundedMemoryStore(new InMemoryMemoryStore(), 10, 0);

        assertThrows(IllegalArgumentException.class, () -> store.upsert(fact("f1", 1, Instant.now())));
    }

    @Test
    void evictsOldestFactWhenScopeBudgetIsExceeded() {
        MemoryStore store = new BoundedMemoryStore(new InMemoryMemoryStore(), 2, 10);
        MemoryScope scope = MemoryScope.project("qoc", "alice");
        store.upsert(fact("old", 0, Instant.parse("2026-01-01T00:00:00Z"), scope));
        store.upsert(fact("middle", 0, Instant.parse("2026-06-01T00:00:00Z"), scope));
        store.upsert(fact("new", 0, Instant.parse("2026-12-01T00:00:00Z"), scope));

        List<Fact> active = store.query(new MemoryQuery(
                null, null, null, null, 10, scope, false));

        assertEquals(List.of("new", "middle"), active.stream().map(Fact::factId).toList());
    }

    private static Fact fact(String id, int tier, Instant time) {
        return fact(id, tier, time, MemoryScope.global());
    }

    private static Fact fact(String id, int tier, Instant time, MemoryScope scope) {
        return new Fact(id, "Entity", "relation-" + id, id, time, time, null,
                List.of(), 1.0, tier, scope);
    }
}
