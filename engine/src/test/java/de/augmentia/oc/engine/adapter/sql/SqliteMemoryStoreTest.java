package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.adapter.sqlite.SqliteMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteMemoryStoreTest {

    private static DataSource dataSource;

    @BeforeAll
    static void migrate() throws Exception {
        // keep
        java.nio.file.Path dbPath = java.nio.file.Files.createTempFile("qoc", ".db");
        java.nio.file.Files.deleteIfExists(dbPath);
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + dbPath);
        dataSource = source;
        de.augmentia.oc.engine.adapter.sqlite.Sqlite.enableWal(dataSource);
        org.flywaydb.core.Flyway.configure().dataSource(dataSource).locations("classpath:db/migration-sqlite").load().migrate();
    }

    @BeforeEach
    void cleanup() throws Exception {
        try (var c = dataSource.getConnection(); var s = c.createStatement()) {
            s.execute("delete from memory_retirement");
            s.execute("delete from memory_fact");
        }
    }

    @Test
    void upsertAndQuery() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        Fact f = new Fact("f1", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0);
        store.upsert(f);
        List<Fact> results = store.query(new MemoryQuery("Quarkus", null, null, null, 10));
        assertThat(results).hasSize(1);
        assertThat(results.get(0).factId()).isEqualTo("f1");
        assertThat(results.get(0).value()).isEqualTo("3.40");
    }

    @Test
    void upsertIdempotent() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        Fact f = new Fact("f2", "Java", "version", "21", Instant.now(), null, null, List.of(), 1.0, 0);
        store.upsert(f);
        store.upsert(f);
        List<Fact> results = store.query(new MemoryQuery("Java", "version", null, null, 10));
        assertThat(results).hasSize(1);
    }

    @Test
    void asOfReturnsHistorical() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        Instant past = Instant.now().minusSeconds(100);
        Fact f = new Fact("f3", "Quarkus", "version", "3.39", past, past, null, List.of(), 1.0, 0);
        store.upsert(f);
        var result = store.asOf("Quarkus", "version", past.plusSeconds(10));
        assertThat(result).isPresent();
        assertThat(result.get().value()).isEqualTo("3.39");
    }

    @Test
    void checkAnswerable() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        store.upsert(new Fact("f4", "Quarkus", "version", "3.40", Instant.now(), null, null, List.of(), 1.0, 0));
        var r = store.checkAnswerable("What is the Quarkus version?");
        assertThat(r.answerable()).isTrue();
    }

    @Test
    void diffShowsChangedFactVersions() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        Instant before = Instant.now().minusSeconds(10);
        store.upsert(new Fact("change", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.upsert(new Fact("change", "Quarkus", "version", "3.41",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        var diff = store.diff(before);

        assertThat(diff.changed()).extracting(Fact::value).contains("3.40");
    }

    @Test
    void diffShowsAdded() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        Instant before = Instant.now().minusSeconds(10);
        store.upsert(new Fact("f5", "Java", "version", "21", Instant.now(), null, null, List.of(), 1.0, 0));
        var diff = store.diff(before);
        assertThat(diff.added()).isNotEmpty();
    }

    @Test
    void retireRecordsAudit() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        store.upsert(new Fact("audit", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.retire("audit", "superseded", "newer");

        var retirements = store.retirements(MemoryScope.global(), 10);
        assertThat(retirements).hasSize(1);
        assertThat(retirements.get(0).factId()).isEqualTo("audit");
        assertThat(retirements.get(0).reason()).isEqualTo("superseded");
        assertThat(retirements.get(0).supersededBy()).isEqualTo("newer");
    }

    @Test
    void migrationPreservesExistingGlobalFacts() throws Exception {
        java.nio.file.Path dbPath = java.nio.file.Files.createTempFile("qoc-migrate", ".db");
        java.nio.file.Files.deleteIfExists(dbPath);
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + dbPath);
        de.augmentia.oc.engine.adapter.sqlite.Sqlite.enableWal(source);
        org.flywaydb.core.Flyway.configure().dataSource(source)
                .locations("classpath:db/migration-sqlite")
                .target(org.flywaydb.core.api.MigrationVersion.fromVersion("14"))
                .load().migrate();
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("insert into memory_fact (fact_id, entity, relation, value_json, event_time, "
                    + "valid_from, valid_to, provenance_json, confidence, tier) values "
                    + "('legacy', 'Quarkus', 'version', '\"3.40\"', '2026-01-01T00:00:00Z', "
                    + "'2026-01-01T00:00:00Z', null, '[]', 1.0, 0)");
        }
        org.flywaydb.core.Flyway.configure().dataSource(source)
                .locations("classpath:db/migration-sqlite").load().migrate();
        MemoryStore store = new SqliteMemoryStore(source);

        List<Fact> facts = store.query(new MemoryQuery("Quarkus", null, null, null, 10));

        assertThat(facts).extracting(Fact::factId).containsExactly("legacy");
        assertThat(facts.get(0).scope()).isEqualTo(MemoryScope.global());
    }

    @Test
    void versionIsStoredInTheDatabase() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        long before = store.version();
        store.upsert(new Fact("versioned", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        assertThat(store.version()).isGreaterThan(before);
    }

    @Test
    void purgesOldRetirementAudit() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        store.upsert(new Fact("audit-old", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.retire("audit-old", "superseded", "newer");

        assertThat(store.purgeRetirementsBefore(Instant.now().plusSeconds(5),
                MemoryScope.global())).isEqualTo(1);
        assertThat(store.retirements(MemoryScope.global(), 10)).isEmpty();
    }

    @Test
    void listsScopesForMaintenance() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        MemoryScope scope = MemoryScope.project("qoc", "alice");
        store.upsert(new Fact("scope", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0, scope));

        assertThat(store.scopes()).contains(scope);
    }

    @Test
    void deleteAllRemovesOnlyTheScope() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(new Fact("a", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0, alice));
        store.upsert(new Fact("b", "Quarkus", "version", "3.39",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0, bob));

        assertThat(store.deleteAll(alice)).isEqualTo(1);
        assertThat(store.query(new MemoryQuery(null, null, null, null, 10, alice, false))).isEmpty();
        assertThat(store.query(new MemoryQuery(null, null, null, null, 10, bob, false))).hasSize(1);
    }

    @Test
    void deleteRemovesFact() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        store.upsert(new Fact("delete-me", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.delete("delete-me", MemoryScope.global());
        assertThat(store.query(new MemoryQuery(null, null, null, null, 10))).isEmpty();
    }

    @Test
    void multiValuePolicyKeepsConflictingValuesActive() {
        MemoryStore store = new SqliteMemoryStore(dataSource,
                de.augmentia.oc.engine.core.model.MemoryConflictPolicy.MULTI_VALUE);
        store.upsert(new Fact("one", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.upsert(new Fact("two", "Quarkus", "version", "3.41",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        List<Fact> active = store.query(new MemoryQuery("Quarkus", "version", null, null, 10));
        assertThat(active).extracting(Fact::factId).containsExactlyInAnyOrder("one", "two");
    }

    @Test
    void rejectPolicyRejectsConflictingValues() {
        MemoryStore store = new SqliteMemoryStore(dataSource,
                de.augmentia.oc.engine.core.model.MemoryConflictPolicy.REJECT);
        store.upsert(new Fact("one", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.upsert(
                new Fact("two", "Quarkus", "version", "3.41",
                        Instant.now(), Instant.now(), null, List.of(), 1.0, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.query(new MemoryQuery("Quarkus", "version", null, null, 10)))
                .extracting(Fact::factId).containsExactly("one");
    }

    @Test
    void scopeIsolation() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(new Fact("a", "Quarkus", "version", "3.40",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0, alice));
        store.upsert(new Fact("b", "Quarkus", "version", "3.39",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0, bob));

        assertThat(store.query(new MemoryQuery(null, null, null, null, 10, alice, false)))
                .extracting(Fact::factId).containsExactly("a");
        assertThat(store.query(new MemoryQuery(null, null, null, null, 10, bob, false)))
                .extracting(Fact::factId).containsExactly("b");
        assertThat(store.query(new MemoryQuery(null, null, null, null, 10)))
                .isEmpty();
    }

    @Test
    void retiredFactsHiddenByDefault() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        store.upsert(new Fact("active", "Quarkus", "state", "current",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.upsert(new Fact("old", "Quarkus", "old-state", "3.39",
                Instant.now(), Instant.now(), null, List.of(), 1.0, 0));
        store.retire("old", "superseded", "active");

        assertThat(store.query(new MemoryQuery(null, null, null, null, 10)))
                .extracting(Fact::factId).containsExactly("active");
        assertThat(store.query(new MemoryQuery(null, null, null, null, 10,
                MemoryScope.global(), true))).hasSize(2);
    }

    @Test
    void retireFact() {
        MemoryStore store = new SqliteMemoryStore(dataSource);
        Fact f = new Fact("f6", "Quarkus", "version", "3.38", Instant.now(), null, null, List.of(), 1.0, 0);
        store.upsert(f);
        store.retire("f6", "outdated", "f7");
        var result = store.asOf("Quarkus", "version", Instant.now().plusSeconds(10));
        assertThat(result).isEmpty();
    }
}