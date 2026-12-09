package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.adapter.memory.InMemoryProvenanceStore;
import de.augmentia.oc.engine.adapter.sqlite.SqliteProvenanceStore;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;
import de.augmentia.oc.engine.core.port.store.ProvenanceStoreFactory;

import javax.sql.DataSource;
import java.util.logging.Logger;

/**
 * Default provenance-store factory: in-memory, SQLite or PostgreSQL depending
 * on the configured backend and data source.
 */
public final class DefaultProvenanceStoreFactory implements ProvenanceStoreFactory {

    private static final Logger LOG = Logger.getLogger(DefaultProvenanceStoreFactory.class.getName());

    @Override
    public ProvenanceStore create(String backend, boolean memoryMode, DataSource dataSource) {
        String resolved = backend == null ? "auto" : backend.trim().toLowerCase();
        if ("auto".equals(resolved)) {
            resolved = memoryMode ? "memory" : "sql";
        }
        if ("memory".equals(resolved) || "inmemory".equals(resolved)) {
            return new InMemoryProvenanceStore();
        }
        if (dataSource == null) {
            LOG.warning("Provenance backend 'sql' requested but no dataSource; falling back to in-memory");
            return new InMemoryProvenanceStore();
        }
        if (memoryMode) return new InMemoryProvenanceStore();
        if (SqlBackend.isSqlite(dataSource)) return new SqliteProvenanceStore(dataSource);
        return new SqlProvenanceStore(dataSource);
    }
}
