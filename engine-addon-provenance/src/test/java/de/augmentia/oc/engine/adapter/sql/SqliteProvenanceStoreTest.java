package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.adapter.sqlite.SqliteProvenanceStore;
import de.augmentia.oc.engine.core.model.ContextBlockRef;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ProvenanceRecord;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SourceRef;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteProvenanceStoreTest {

    private static DataSource dataSource;

    @BeforeAll
    static void migrate() throws Exception {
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
            s.execute("delete from provenance_record");
        }
    }

    @Test
    void appendAndByMessage() {
        ProvenanceStore store = new SqliteProvenanceStore(dataSource);
        SessionId sid = SessionId.create();
        MessageId mid = MessageId.create();
        ProvenanceRecord rec = new ProvenanceRecord(mid, List.of(new ContextBlockRef("instruction", "i1", "file")), List.of("tr1"), List.of(new SourceRef("file:///a", "abc", "text/plain")), null, "hash123", Instant.now());
        store.append(sid, rec);
        List<ProvenanceRecord> results = store.byMessage(sid, mid);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).promptHash()).isEqualTo("hash123");
        assertThat(results.get(0).toolResultIds()).contains("tr1");
    }

    @Test
    void bySession() {
        ProvenanceStore store = new SqliteProvenanceStore(dataSource);
        SessionId sid = SessionId.create();
        store.append(sid, new ProvenanceRecord(MessageId.create(), List.of(), List.of(), List.of(), null, "h1", Instant.now()));
        store.append(sid, new ProvenanceRecord(MessageId.create(), List.of(), List.of(), List.of(), null, "h2", Instant.now()));
        List<ProvenanceRecord> results = store.bySession(sid, 10);
        assertThat(results).hasSize(2);
    }

    @Test
    void latest() {
        ProvenanceStore store = new SqliteProvenanceStore(dataSource);
        SessionId sid = SessionId.create();
        store.append(sid, new ProvenanceRecord(MessageId.create(), List.of(), List.of(), List.of(), null, "h1", Instant.now()));
        assertThat(store.latest(sid)).isPresent();
    }

    @Test
    void deleteBySessionIsScoped() {
        ProvenanceStore store = new SqliteProvenanceStore(dataSource);
        SessionId first = SessionId.create();
        SessionId second = SessionId.create();
        ProvenanceRecord record = new ProvenanceRecord(MessageId.create(), List.of(), List.of(),
                List.of(), null, "h", Instant.now());
        store.append(first, record);
        store.append(second, record);

        store.deleteBySession(first);

        assertThat(store.bySession(first, 10)).isEmpty();
        assertThat(store.bySession(second, 10)).hasSize(1);
    }

    @Test
    void byMessageEmpty() {
        ProvenanceStore store = new SqliteProvenanceStore(dataSource);
        SessionId sid = SessionId.create();
        List<ProvenanceRecord> results = store.byMessage(sid, MessageId.create());
        assertThat(results).isEmpty();
    }
}