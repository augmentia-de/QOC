package de.augmentia.oc.engine.adapter.sql;

import javax.sql.DataSource;

/** PostgreSQL provenance store. */
public final class SqlProvenanceStore extends AbstractJdbcProvenanceStore {
    public SqlProvenanceStore(DataSource dataSource) {
        super(dataSource, PostgresDialect.INSTANCE);
    }
}