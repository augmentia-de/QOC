package de.augmentia.oc.engine.adapter.sql;

import javax.sql.DataSource;

/** PostgreSQL-backed human task store. */
public final class SqlHumanTasks extends AbstractJdbcHumanTasks {

    public SqlHumanTasks(DataSource dataSource) {
        super(dataSource, PostgresDialect.INSTANCE);
    }
}
