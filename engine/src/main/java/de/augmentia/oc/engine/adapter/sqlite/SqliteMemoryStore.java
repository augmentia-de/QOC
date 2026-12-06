package de.augmentia.oc.engine.adapter.sqlite;

import de.augmentia.oc.engine.adapter.sql.AbstractJdbcMemoryStore;
import de.augmentia.oc.engine.core.model.MemoryConflictPolicy;

import javax.sql.DataSource;

/** SQLite memory store. */
public final class SqliteMemoryStore extends AbstractJdbcMemoryStore {

    public SqliteMemoryStore(DataSource dataSource) {
        this(dataSource, MemoryConflictPolicy.RETIRE_ON_CONFLICT);
    }

    public SqliteMemoryStore(DataSource dataSource, MemoryConflictPolicy conflictPolicy) {
        super(dataSource, SqliteDialect.INSTANCE, conflictPolicy);
    }
}
