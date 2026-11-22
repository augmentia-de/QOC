package de.augmentia.oc.engine.adapter.sql;

import javax.sql.DataSource;

/**
 * Backend detection helpers for SQL data sources.
 *
 * <p>Kept inside the SQL adapter package so that {@code java.sql} types stay
 * confined to the adapter layer (ArchUnit rule {@code javaSqlOnlyInSqlAdapter}).</p>
 */
public final class SqlBackend {

    private SqlBackend() {
    }

    /**
     * Best-effort detection of a SQLite backend by inspecting the JDBC URL.
     *
     * @return {@code true} when the data source points to SQLite, {@code false}
     *         for any other backend or when the metadata cannot be read
     */
    public static boolean isSqlite(DataSource dataSource) {
        if (dataSource == null) {
            return false;
        }
        try (java.sql.Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL();
            return url != null && url.contains("sqlite");
        } catch (java.sql.SQLException e) {
            return false;
        }
    }
}
