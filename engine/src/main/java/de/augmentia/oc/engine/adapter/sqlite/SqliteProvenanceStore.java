package de.augmentia.oc.engine.adapter.sqlite;

import de.augmentia.oc.engine.adapter.sql.AbstractJdbcProvenanceStore;
import de.augmentia.oc.engine.adapter.sql.SqlDialect;

import javax.sql.DataSource;

/** SQLite provenance store. */
public final class SqliteProvenanceStore extends AbstractJdbcProvenanceStore {
    public SqliteProvenanceStore(DataSource dataSource) {
        super(dataSource, SqliteDialect.INSTANCE);
    }
}