package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.core.model.MemoryConflictPolicy;

import javax.sql.DataSource;

/** PostgreSQL memory store. */
public final class SqlMemoryStore extends AbstractJdbcMemoryStore {

    public SqlMemoryStore(DataSource dataSource) {
        this(dataSource, MemoryConflictPolicy.RETIRE_ON_CONFLICT);
    }

    public SqlMemoryStore(DataSource dataSource, MemoryConflictPolicy conflictPolicy) {
        super(dataSource, PostgresDialect.INSTANCE, conflictPolicy);
    }
}
