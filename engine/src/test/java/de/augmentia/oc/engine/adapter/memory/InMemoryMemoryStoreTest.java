package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryConflictPolicy;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryMemoryStoreTest {

    @Test
    void upsertAndQuery() {
        MemoryStore store = new InMemoryMemoryStore();
        Fact f = new Fact("f1", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0);
        store.upsert(f);
        List<Fact> results = store.query(new MemoryQuery("Quarkus", null, null, null, 10));
        assertEquals(1, results.size());
        assertEquals("f1", results.get(0).factId());
    }

    @Test
    void multiValuePolicyKeepsConflictingValuesActive() {
        MemoryStore store = new InMemoryMemoryStore(MemoryConflictPolicy.MULTI_VALUE);
        store.upsert(new Fact("one", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.upsert(new Fact("two", "Quarkus", "version", "3.41",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        assertEquals(2, store.query(new MemoryQuery("Quarkus", "version", null, null, 10)).size());
    }

    @Test
    void rejectPolicyRejectsConflictingValues() {
        MemoryStore store = new InMemoryMemoryStore(MemoryConflictPolicy.REJECT);
        store.upsert(new Fact("one", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        assertThrows(IllegalArgumentException.class, () -> store.upsert(
                new Fact("two", "Quarkus", "version", "3.41",
                        Instant.now(), Instant.now(), null, List.of(), 1.0, 0)));
        assertEquals(1, store.query(new MemoryQuery("Quarkus", "version", null, null, 10)).size());
    }

    @Test
    void sharedStateSharesFactsAndVersion() {
        MemoryStoreState state = MemoryStoreState.create();
        MemoryStore first = InMemoryMemoryStore.shared(state);
        MemoryStore second = InMemoryMemoryStore.shared(state);
        first.upsert(new Fact("shared", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        assertEquals(1, second.query(new MemoryQuery("Quarkus", "version", null, null, 10)).size());
        assertTrue(second.version() >= 1);
        assertSame(MemoryStoreState.shared("test-namespace"),
                MemoryStoreState.shared("test-namespace"));
        assertThrows(IllegalArgumentException.class, () -> MemoryStoreState.shared(" "));
    }

    @Test
    void retireMarksFact() {
        MemoryStore store = new InMemoryMemoryStore();
        Fact f = new Fact("f1", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0);
        store.upsert(f);
        store.retire("f1", "outdated", "f2");
        assertTrue(store.query(new MemoryQuery("Quarkus", "version", null, null, 10)).isEmpty());
        List<Fact> history = store.query(new MemoryQuery(
                "Quarkus", "version", null, null, 10, MemoryScope.global(), true));
        assertEquals(1, history.size());
        assertTrue(history.get(0).validTo().isBefore(Instant.now().plusSeconds(1)));
    }

    @Test
    void asOfReturnsHistorical() {
        MemoryStore store = new InMemoryMemoryStore();
        Instant past = Instant.now().minusSeconds(100);
        Fact f = new Fact("f1", "Quarkus", "version", "3.40", past, past, null, List.of(), 1.0, 0);
        store.upsert(f);
        var result = store.asOf("Quarkus", "version", past.plusSeconds(10));
        assertTrue(result.isPresent());
        assertEquals("3.40", result.get().value());
    }

    @Test
    void checkAnswerable() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(new Fact("f1", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0));
        AnswerabilityResult r = store.checkAnswerable("What is the Quarkus version?");
        assertTrue(r.answerable());
    }

    @Test
    void diffShowsChangedFactVersions() {
        MemoryStore store = new InMemoryMemoryStore();
        Instant before = Instant.now().minusSeconds(10);
        Fact first = new Fact("f1", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0);
        store.upsert(first);
        store.upsert(new Fact("f1", "Quarkus", "version", "3.41",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        MemoryDiff diff = store.diff(before);

        assertEquals(1, diff.changed().size());
        assertEquals("3.40", diff.changed().get(0).value());
    }

    @Test
    void diffShowsAdded() {
        MemoryStore store = new InMemoryMemoryStore();
        Instant before = Instant.now().minusSeconds(10);
        store.upsert(new Fact("f1", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0));
        MemoryDiff diff = store.diff(before);
        assertEquals(1, diff.added().size());
    }

    @Test
    void queryByText() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(new Fact("f1", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0));
        store.upsert(new Fact("f2", "Java", "version", "21", Instant.now(), null, null, List.of(), 1.0, 0));
        List<Fact> results = store.query(new MemoryQuery(null, null, null, "Quarkus", 10));
        assertEquals(1, results.size());
        assertEquals("Quarkus", results.get(0).entity());
    }

    @Test
    void queryLimit() {
        MemoryStore store = new InMemoryMemoryStore();
        for (int i = 0; i < 5; i++) {
            store.upsert(new Fact("f" + i, "E", "r" + i, "v" + i, Instant.now(), null, null, List.of(), 1.0, 0));
        }
        List<Fact> results = store.query(new MemoryQuery("E", null, null, null, 3));
        assertEquals(3, results.size());
    }

    @Test
    void scopeIsolation() {
        MemoryStore store = new InMemoryMemoryStore();
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(fact("alice-fact", "Quarkus", "version", "3.40", alice));
        store.upsert(fact("bob-fact", "Quarkus", "version", "3.39", bob));

        List<Fact> aliceFacts = store.query(new MemoryQuery(
                null, null, null, null, 10, alice, false));
        List<Fact> bobFacts = store.query(new MemoryQuery(
                null, null, null, null, 10, bob, false));

        assertEquals(List.of("alice-fact"), aliceFacts.stream().map(Fact::factId).toList());
        assertEquals(List.of("bob-fact"), bobFacts.stream().map(Fact::factId).toList());
    }

    @Test
    void sameFactIdCanExistInDifferentScopes() {
        MemoryStore store = new InMemoryMemoryStore();
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(fact("shared", "Quarkus", "version", "3.40", alice));
        store.upsert(fact("shared", "Quarkus", "version", "3.39", bob));

        assertEquals("3.40", store.query(new MemoryQuery(null, null, null, null, 10, alice, false))
                .get(0).value());
        assertEquals("3.39", store.query(new MemoryQuery(null, null, null, null, 10, bob, false))
                .get(0).value());
    }

    @Test
    void conflictRetirementStaysInsideScope() {
        MemoryStore store = new InMemoryMemoryStore();
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(fact("alice-old", "Quarkus", "version", "3.40", alice));
        store.upsert(fact("bob-fact", "Quarkus", "version", "3.39", bob));
        store.upsert(fact("alice-new", "Quarkus", "version", "3.41", alice));

        assertEquals(1, store.query(new MemoryQuery(
                null, null, null, null, 10, alice, false)).size());
        assertEquals("3.41", store.query(new MemoryQuery(
                null, null, null, null, 10, alice, false)).get(0).value());
        assertEquals("3.39", store.query(new MemoryQuery(
                null, null, null, null, 10, bob, false)).get(0).value());
    }

    @Test
    void retireRecordsAudit() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("f1", "Quarkus", "version", "3.40", MemoryScope.global()));
        store.retire("f1", "superseded", "f2");
        var retirements = store.retirements(MemoryScope.global(), 10);
        assertEquals(1, retirements.size());
        assertEquals("f1", retirements.get(0).factId());
        assertEquals("superseded", retirements.get(0).reason());
        assertEquals("f2", retirements.get(0).supersededBy());
    }

    @Test
    void purgesOldRetirementAudit() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("f1", "Quarkus", "version", "3.40", MemoryScope.global()));
        store.retire("f1", "superseded", "f2");
        assertEquals(1, store.retirements(MemoryScope.global(), 10).size());
        assertEquals(1, store.purgeRetirementsBefore(
                Instant.now().plusSeconds(5), MemoryScope.global()));
        assertEquals(0, store.retirements(MemoryScope.global(), 10).size());
    }

    @Test
    void listsScopesForMaintenance() {
        MemoryStore store = new InMemoryMemoryStore();
        MemoryScope scope = MemoryScope.project("qoc", "alice");
        store.upsert(fact("f1", "Quarkus", "version", "3.40", scope));
        assertEquals(List.of(scope), store.scopes());
    }

    @Test
    void deleteAllRemovesOnlyTheScope() {
        MemoryStore store = new InMemoryMemoryStore();
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(fact("a", "Quarkus", "version", "3.40", alice));
        store.upsert(fact("b", "Quarkus", "version", "3.39", bob));

        assertEquals(1, store.deleteAll(alice));
        assertTrue(store.query(new MemoryQuery(null, null, null, null, 10, alice, false)).isEmpty());
        assertEquals(1, store.query(new MemoryQuery(null, null, null, null, 10, bob, false)).size());
    }

    @Test
    void deleteRemovesFact() {
        MemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("f1", "Quarkus", "version", "3.40", MemoryScope.global()));
        store.delete("f1", MemoryScope.global());
        assertTrue(store.query(new MemoryQuery("Quarkus", null, null, null, 10)).isEmpty());
    }

    @Test
    void noOpStore() {
        MemoryStore store = de.augmentia.oc.engine.core.noop.NoOpMemoryStore.INSTANCE;
        store.upsert(new Fact("f1", "E", "r", "v", Instant.now(), null, null, List.of(), 1.0, 0));
        assertTrue(store.query(new MemoryQuery("E", null, null, null, 10)).isEmpty());
        assertTrue(store.asOf("E", "r", Instant.now()).isEmpty());
    }

    private static Fact fact(String id, String entity, String relation, String value, MemoryScope scope) {
        return new Fact(id, entity, relation, value, Instant.now(), Instant.now(), null,
                List.of(), 1.0, 0, scope);
    }
}
