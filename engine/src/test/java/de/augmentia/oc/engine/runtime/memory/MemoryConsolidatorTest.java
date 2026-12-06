package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MemoryConsolidatorTest {

    @Test
    void retiresDuplicateFactsAndKeepsTheBestOne() {
        var store = new InMemoryMemoryStore();
        MemoryScope scope = MemoryScope.global();
        store.upsert(new Fact("low", "Quarkus", "version", "3.40",
                Instant.parse("2026-01-01T00:00:00Z"), null, null,
                List.of(), 0.5, 1, scope));
        store.upsert(new Fact("high", "Quarkus", "version", "3.40",
                Instant.parse("2026-06-01T00:00:00Z"), null, null,
                List.of(), 1.0, 0, scope));

        MemoryConsolidator.ConsolidationReport report = MemoryConsolidator.consolidate(store, scope);

        assertEquals(1, report.duplicateGroups());
        assertEquals(1, report.factsRetired());
        List<Fact> active = store.query(new MemoryQuery(null, null, null, null, 10, scope, false));
        assertEquals(List.of("high"), active.stream().map(Fact::factId).toList());
    }

    @Test
    void leavesDistinctFactsUntouched() {
        var store = new InMemoryMemoryStore();
        store.upsert(new Fact("a", "Quarkus", "version", "3.40",
                Instant.now(), null, null, List.of(), 1.0, 0));
        store.upsert(new Fact("b", "Quarkus", "license", "Apache",
                Instant.now(), null, null, List.of(), 1.0, 0));

        MemoryConsolidator.ConsolidationReport report =
                MemoryConsolidator.consolidate(store, MemoryScope.global());

        assertEquals(0, report.duplicateGroups());
        assertEquals(0, report.factsRetired());
    }
}
