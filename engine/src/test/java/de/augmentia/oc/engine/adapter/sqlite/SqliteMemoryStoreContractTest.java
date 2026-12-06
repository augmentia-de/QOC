package de.augmentia.oc.engine.adapter.sqlite;

import de.augmentia.oc.engine.contract.MemoryStoreContract;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteMemoryStoreContractTest extends MemoryStoreContract {

    private static DataSource dataSource;

    @BeforeAll
    static void migrate() throws Exception {
        java.nio.file.Path dbPath = java.nio.file.Files.createTempFile("qoc-contract", ".db");
        java.nio.file.Files.deleteIfExists(dbPath);
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + dbPath);
        Sqlite.enableWal(source);
        dataSource = source;
        Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration-sqlite").load().migrate();
    }

    @Override
    protected MemoryStore store() {
        return new SqliteMemoryStore(dataSource);
    }

    @Override
    protected void reset() throws Exception {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("delete from memory_fact_change");
            statement.execute("delete from memory_retirement");
            statement.execute("delete from memory_fact");
        }
    }

    @Test
    void scopeValidityIndexExists() throws Exception {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(
                     "select name from sqlite_master where type = 'index' and name = ?")) {
            statement.setString(1, "memory_fact_scope_validity_idx");
            try (var result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
            }
        }
    }
}
