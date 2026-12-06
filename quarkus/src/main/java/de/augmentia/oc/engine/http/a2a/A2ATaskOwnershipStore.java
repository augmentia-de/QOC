package de.augmentia.oc.engine.http.a2a;

import de.augmentia.oc.engine.adapter.sql.A2ATaskOwnerSql;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Logger;

/**
 * Durable A2A task ownership. Database-backed profiles survive restarts and
 * can be shared by multiple instances; memory profiles use a bounded process
 * fallback.
 */
@ApplicationScoped
public class A2ATaskOwnershipStore {
    private static final Logger LOG = Logger.getLogger(A2ATaskOwnershipStore.class.getName());

    @Inject
    jakarta.enterprise.inject.Instance<DataSource> dataSource;

    @Inject
    @ConfigProperty(name = "engine.storage", defaultValue = "")
    String storageKind;

    private final ConcurrentMap<String, String> fallback = new ConcurrentHashMap<>();

    private DataSource ds() {
        if ("memory".equalsIgnoreCase(storageKind)) return null;
        return dataSource != null && dataSource.isResolvable() ? dataSource.get() : null;
    }

    public Optional<String> owner(String taskId) {
        if (taskId == null || taskId.isBlank()) return Optional.empty();
        DataSource db = ds();
        if (db != null) {
            try {
                Optional<String> owner = A2ATaskOwnerSql.owner(db, taskId);
                if (owner.isPresent()) return owner;
            } catch (SQLException | RuntimeException e) {
                LOG.warning("a2a owner lookup failed: " + e.getMessage());
            }
        }
        return Optional.ofNullable(fallback.get(taskId));
    }

    public void record(String taskId, String ownerId) {
        if (taskId == null || taskId.isBlank()) return;
        String owner = ownerId == null || ownerId.isBlank() ? "anonymous" : ownerId;
        DataSource db = ds();
        if (db != null) {
            try {
                A2ATaskOwnerSql.record(db, taskId, owner);
                fallback.remove(taskId);
                return;
            } catch (SQLException | RuntimeException e) {
                LOG.warning("a2a owner persist failed: " + e.getMessage());
            }
        }
        fallback.putIfAbsent(taskId, owner);
    }

    public boolean recorded(String taskId) {
        return owner(taskId).isPresent();
    }
}
