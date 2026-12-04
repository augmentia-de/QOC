package de.augmentia.oc.engine.adapter.sqlite;

import de.augmentia.oc.engine.adapter.sql.AbstractJdbcHumanTasks;

import javax.sql.DataSource;

/** SQLite-backed human task store. */
public final class SqliteHumanTasks extends AbstractJdbcHumanTasks {

    public SqliteHumanTasks(DataSource dataSource) {
        super(dataSource, de.augmentia.oc.engine.adapter.sqlite.SqliteDialect.INSTANCE);
    }
}
