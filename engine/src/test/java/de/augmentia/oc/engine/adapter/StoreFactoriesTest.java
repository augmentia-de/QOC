package de.augmentia.oc.engine.adapter;

import de.augmentia.oc.engine.adapter.sql.SqlStores;
import de.augmentia.oc.engine.adapter.sqlite.SqliteStores;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

class StoreFactoriesTest {

    @Test
    void postgresAndSqliteFactoriesCreateAllPortsWithoutConnecting() {
        DataSource dataSource = new PGSimpleDataSource();

        var postgres = SqlStores.create(dataSource);
        assertThat(postgres.sessions()).isNotNull();
        assertThat(postgres.journal()).isNotNull();
        assertThat(postgres.toolCache()).isNotNull();

        var sqlite = SqliteStores.create(dataSource);
        assertThat(sqlite.sessions()).isNotNull();
        assertThat(sqlite.journal()).isNotNull();
        assertThat(sqlite.toolCache()).isNotNull();
    }
}
