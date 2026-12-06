package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.contract.MemoryStoreContract;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class PostgresMemoryStoreContractTest extends MemoryStoreContract {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static DataSource dataSource;

    @BeforeAll
    static void migrate() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        dataSource = source;
        Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration").load().migrate();
    }

    @Override
    protected MemoryStore store() {
        return new SqlMemoryStore(dataSource);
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
                     "select to_regclass(?)")) {
            statement.setString(1, "public.memory_fact_scope_validity_idx");
            try (var result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isNotNull();
            }
        }
    }
}
