package de.augmentia.oc.engine.runtime.tool.memory;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryRetrievalServiceTest {

    @Test
    void doesNotMatchSubstringsAsWholeTerms() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("java", "Java", "runtime", "21", Instant.now()));
        store.upsert(fact("javascript", "JavaScript", "platform", "node", Instant.now()));

        List<Fact> results = MemoryRetrievalService.retrieve(store, "Java", 10);

        assertEquals(1, results.size());
        assertEquals("java", results.get(0).factId());
    }

    @Test
    void hidesRetiredFactsByDefault() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("active", "Quarkus", "state_active", "current", Instant.now()));
        store.upsert(fact("retired", "Quarkus", "state_retired", "old", Instant.now()));
        store.retire("retired", "superseded", "active");
        Instant now = Instant.now().plusSeconds(1);

        List<Fact> activeOnly = MemoryRetrievalService.retrieve(
                store, new MemoryQuery(null, null, null, null, 10), "Quarkus", 10, false, now);
        List<Fact> withHistory = MemoryRetrievalService.retrieve(
                store, new MemoryQuery(null, null, null, null, 10), "Quarkus", 10, true, now);

        assertEquals(List.of("active"), activeOnly.stream().map(Fact::factId).toList());
        assertTrue(withHistory.stream().anyMatch(fact -> fact.factId().equals("retired")));
    }

    @Test
    void filtersEntityBeforeTopK() {
        MemoryStore store = new InMemoryMemoryStore();
        for (int i = 0; i < 30; i++) {
            store.upsert(fact("target-" + i, "Target", "property-" + i, "value-" + i, Instant.now()));
            store.upsert(fact("other-" + i, "Other", "property-" + i, "value-" + i, Instant.now()));
        }

        List<Fact> results = MemoryRetrievalService.retrieve(store, "Target", null, "value", 5, false);

        assertEquals(5, results.size());
        assertTrue(results.stream().allMatch(fact -> fact.entity().equals("Target")));
    }

    @Test
    void blankQueryReturnsNewestFacts() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("old", "Old", "state", "old", Instant.parse("2026-01-01T00:00:00Z")));
        store.upsert(fact("new", "New", "state", "new", Instant.parse("2026-12-01T00:00:00Z")));
        store.upsert(fact("middle", "Middle", "state", "middle", Instant.parse("2026-06-01T00:00:00Z")));

        List<Fact> results = MemoryRetrievalService.retrieve(store, "", 2);

        assertEquals(List.of("new", "middle"), results.stream().map(Fact::factId).toList());
    }

    @Test
    void graphExpansionIncludesRelatedFacts() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("q-version", "Quarkus", "version", "3.40", Instant.now()));
        store.upsert(fact("q-license", "Quarkus", "license", "Apache", Instant.now()));
        store.upsert(fact("j-version", "Java", "version", "21", Instant.now()));

        List<Fact> results = MemoryRetrievalService.retrieve(store, "3.40 version", 10);

        assertTrue(results.stream().anyMatch(fact -> fact.factId().equals("q-version")));
        assertTrue(results.stream().anyMatch(fact -> fact.factId().equals("q-license")));
    }

    @Test
    void tieBreakIsDeterministic() {
        MemoryStore store = new InMemoryMemoryStore();
        Instant time = Instant.parse("2026-12-01T00:00:00Z");
        store.upsert(fact("b", "Same", "relation", "value", time));
        store.upsert(fact("a", "Same", "relation", "value", time));

        List<Fact> results = MemoryRetrievalService.retrieve(store, "Same value", 2);

        assertEquals(List.of("a", "b"), results.stream().map(Fact::factId).toList());
    }

    @Test
    void filtersByTags() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(new Fact("java", "Quarkus", "version", "3.40", Instant.now(),
                null, null, List.of(), 1.0, 0, MemoryScope.global(), List.of("java", "build")));
        store.upsert(new Fact("other", "Quarkus", "license", "Apache", Instant.now(),
                null, null, List.of(), 1.0, 0, MemoryScope.global(), List.of("license")));

        List<Fact> results = MemoryRetrievalService.retrieve(
                store, null, null, "Quarkus", 10, false, MemoryScope.global(), List.of("java"));

        assertEquals(List.of("java"), results.stream().map(Fact::factId).toList());
    }

    @Test
    void topKLimitIsBounded() {
        MemoryStore store = new InMemoryMemoryStore();
        for (int i = 0; i < 5; i++) {
            store.upsert(fact("f" + i, "E" + i, "r", "v" + i, Instant.now()));
        }

        List<Fact> results = MemoryRetrievalService.retrieve(store, "E", 0);

        assertFalse(results.isEmpty());
        assertTrue(results.size() <= MemoryToolSupport.MAX_LIMIT);
    }

    private static Fact fact(String id, String entity, String relation, String value, Instant time) {
        return new Fact(id, entity, relation, value, time, time, null, List.of(), 1.0, 0);
    }
}
