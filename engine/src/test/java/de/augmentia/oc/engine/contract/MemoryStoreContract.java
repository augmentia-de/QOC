package de.augmentia.oc.engine.contract;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared behavioral contract for every {@link MemoryStore} adapter.
 *
 * <p>Subclasses provide an isolated store (or reset a shared database) and
 * are responsible for schema setup.</p>
 */
public abstract class MemoryStoreContract {

    protected abstract MemoryStore store();

    /** Removes all memory rows between tests. */
    protected abstract void reset() throws Exception;

    @BeforeEach
    void cleanStore() throws Exception {
        reset();
    }

    @Test
    void upsertsQueriesAndStoresMetadata() {
        Instant now = Instant.now();
        store().upsert(fact("f1", "Quarkus", "version", "3.40", MemoryScope.global(),
                Instant.now(), now, null, List.of("java"), 0.9));

        List<Fact> facts = store().query(new MemoryQuery("Quarkus", "version",
                null, null, 10));

        assertThat(facts).hasSize(1);
        Fact fact = facts.getFirst();
        assertThat(fact.factId()).isEqualTo("f1");
        assertThat(fact.value()).isEqualTo("3.40");
        assertThat(fact.provenance()).containsExactly("test:contract");
        assertThat(fact.tags()).containsExactly("java");
        assertThat(fact.confidence()).isEqualTo(0.9);
    }

    @Test
    void isolatesScopes() {
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store().upsert(fact("a", "Quarkus", "version", "3.40", alice,
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        store().upsert(fact("b", "Quarkus", "version", "3.39", bob,
                Instant.now(), Instant.now(), null, List.of(), 1.0));

        assertThat(store().query(new MemoryQuery(null, null, null, null, 10, alice, false)))
                .extracting(Fact::factId).containsExactly("a");
        assertThat(store().query(new MemoryQuery(null, null, null, null, 10, bob, false)))
                .extracting(Fact::factId).containsExactly("b");
        assertThat(store().query(new MemoryQuery(null, null, null, null, 10)))
                .isEmpty();
    }

    @Test
    void hidesRetiredFactsByDefault() {
        store().upsert(fact("old", "Quarkus", "version", "3.39", MemoryScope.global(),
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        store().retire("old", "superseded", "new");

        assertThat(store().query(new MemoryQuery(null, null, null, null, 10))).isEmpty();
        assertThat(store().query(new MemoryQuery(null, null, null, null, 10,
                MemoryScope.global(), true))).hasSize(1);
    }

    @Test
    void asOfReturnsTheHistoricalVersion() {
        Instant past = Instant.now().minusSeconds(120);
        store().upsert(fact("old", "Quarkus", "version", "3.39", MemoryScope.global(),
                past, past, null, List.of(), 1.0));
        store().upsert(fact("new", "Quarkus", "version", "3.40", MemoryScope.global(),
                Instant.now(), Instant.now(), null, List.of(), 1.0));

        assertThat(store().asOf("Quarkus", "version", past.plusSeconds(10)))
                .map(Fact::value).contains("3.39");
        assertThat(store().asOf("Quarkus", "version", Instant.now().plusSeconds(1)))
                .map(Fact::value).contains("3.40");
    }

    @Test
    void diffReportsChangedVersions() {
        Instant before = Instant.now().minusSeconds(10);
        store().upsert(fact("change", "Quarkus", "version", "3.40", MemoryScope.global(),
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        store().upsert(fact("change", "Quarkus", "version", "3.41", MemoryScope.global(),
                Instant.now(), Instant.now(), null, List.of(), 1.0));

        MemoryDiff diff = store().diff(before);

        assertThat(diff.added()).extracting(Fact::factId).contains("change");
        assertThat(diff.changed()).extracting(Fact::value).contains("3.40");
    }

    @Test
    void auditIsScopedAndPurgeable() {
        MemoryScope scope = MemoryScope.project("qoc", "audit");
        store().upsert(fact("audit", "Quarkus", "version", "3.40", scope,
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        store().retire("audit", "superseded", "newer", scope);

        assertThat(store().retirements(scope, 10)).singleElement()
                .satisfies(retirement -> {
                    assertThat(retirement.factId()).isEqualTo("audit");
                    assertThat(retirement.reason()).isEqualTo("superseded");
                    assertThat(retirement.supersededBy()).isEqualTo("newer");
                });
        assertThat(store().purgeRetirementsBefore(Instant.now().plusSeconds(5), scope))
                .isEqualTo(1);
        assertThat(store().retirements(scope, 10)).isEmpty();
    }

    @Test
    void hardDeleteAndPurgeStayInsideTheScope() {
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store().upsert(fact("a", "Quarkus", "version", "3.40", alice,
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        store().upsert(fact("b", "Quarkus", "version", "3.39", bob,
                Instant.now(), Instant.now(), null, List.of(), 1.0));

        store().delete("a", alice);
        assertThat(store().query(new MemoryQuery(null, null, null, null, 10, alice, true)))
                .isEmpty();

        store().upsert(fact("a2", "Quarkus", "version", "3.41", alice,
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        assertThat(store().deleteAll(alice)).isEqualTo(1);
        assertThat(store().query(new MemoryQuery(null, null, null, null, 10, bob, false)))
                .extracting(Fact::factId).containsExactly("b");
    }

    @Test
    void versionChangesAfterWritesAndRetires() {
        long before = store().version();
        store().upsert(fact("version", "Quarkus", "version", "3.40", MemoryScope.global(),
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        long afterUpsert = store().version();
        store().retire("version", "superseded", "newer");
        long afterRetire = store().version();

        assertThat(afterUpsert).isGreaterThan(before);
        assertThat(afterRetire).isGreaterThan(afterUpsert);
    }

    @Test
    void rejectsUnknownDeleteOnlyWhenUnsupported() {
        // All built-in adapters support scoped hard delete; this test anchors
        // the contract so new adapters cannot silently ignore it.
        store().upsert(fact("delete", "Quarkus", "version", "3.40", MemoryScope.global(),
                Instant.now(), Instant.now(), null, List.of(), 1.0));
        store().delete("delete", MemoryScope.global());
        assertThat(store().query(new MemoryQuery(null, null, null, null, 10))).isEmpty();
    }

    private static Fact fact(String id, String entity, String relation, String value,
                             MemoryScope scope, Instant eventTime, Instant validFrom,
                             Instant validTo, List<String> tags, double confidence) {
        return new Fact(id, entity, relation, value, eventTime, validFrom, validTo,
                List.of("test:contract"), confidence, 0, scope, tags);
    }
}
