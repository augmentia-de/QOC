package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.contract.permission.DataPolicy;
import de.augmentia.oc.engine.core.eval.DataPolicyRules;
import de.augmentia.oc.engine.core.model.MemoryConflictPolicy;
import de.augmentia.oc.engine.core.noop.NoOpDataPolicy;
import de.augmentia.oc.engine.core.noop.NoOpDecisionModel;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import de.augmentia.oc.engine.core.port.runtime.MetricsPort;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;
import de.augmentia.oc.engine.core.port.store.ProvenanceStoreFactory;
import de.augmentia.oc.engine.core.wiring.AddonLoader;
import de.augmentia.oc.engine.runtime.memory.BoundedMemoryStore;
import de.augmentia.oc.engine.runtime.memory.MetricsMemoryStore;
import de.augmentia.oc.engine.runtime.provider.client.TypeSafeDecisionAdapter;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.logging.Logger;
import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.adapter.memory.MemoryStoreState;
import de.augmentia.oc.engine.adapter.sql.SqlBackend;
import de.augmentia.oc.engine.adapter.sql.SqlMemoryStore;
import de.augmentia.oc.engine.adapter.sqlite.SqliteMemoryStore;

/**
 * Builds the optional extension ports (memory, provenance, data policy) from
 * plain configuration values.
 *
 * <p>Pure factory code: no CDI, no Quarkus, no engine state. {@link Engine}
 * keeps the caching and the wiring, this class owns the backend selection.</p>
 */
final class EnginePortFactories {

    private static final Logger LOG = Logger.getLogger(EnginePortFactories.class.getName());

    private EnginePortFactories() {
    }

    /** Configuration relevant for the memory store. */
    record MemorySettings(
            boolean enabled,
            String backend,
            boolean memoryMode,
            String conflictPolicy,
            String inMemoryNamespace,
            int maxFacts,
            int maxTier) {
    }

    static MemoryStore memoryStore(MemorySettings settings, DataSource dataSource, MetricsPort metrics) {
        if (!settings.enabled()) return null; // NoOpMemoryStore via ExtensionPorts default
        String backend = settings.backend() == null ? "auto" : settings.backend().trim().toLowerCase();
        if ("auto".equals(backend)) {
            backend = settings.memoryMode() ? "memory" : "sql";
        }
        MemoryConflictPolicy conflictPolicy;
        try {
            conflictPolicy = MemoryConflictPolicy.parse(settings.conflictPolicy());
        } catch (IllegalArgumentException e) {
            LOG.warning("Invalid memory conflict policy; using retire-on-conflict: " + e.getMessage());
            conflictPolicy = MemoryConflictPolicy.RETIRE_ON_CONFLICT;
        }
        MemoryStore store;
        if ("memory".equals(backend) || "inmemory".equals(backend)) {
            store = inMemory(settings.inMemoryNamespace(), conflictPolicy);
        } else if (dataSource == null) {
            LOG.warning("Memory backend 'sql' requested but no dataSource; falling back to in-memory");
            store = inMemory(settings.inMemoryNamespace(), conflictPolicy);
        } else {
            try {
                if (settings.memoryMode()) {
                    store = inMemory(settings.inMemoryNamespace(), conflictPolicy);
                } else if (SqlBackend.isSqlite(dataSource)) {
                    store = new SqliteMemoryStore(
                            dataSource, conflictPolicy);
                } else {
                    store = new SqlMemoryStore(
                            dataSource, conflictPolicy);
                }
            } catch (RuntimeException e) {
                LOG.warning("Memory store creation failed: " + e.getMessage());
                store = inMemory(settings.inMemoryNamespace(), conflictPolicy);
            }
        }
        if (metrics != null) {
            store = new MetricsMemoryStore(store, metrics);
        }
        if (settings.maxFacts() <= 0 && settings.maxTier() < 0) return store;
        return new BoundedMemoryStore(store, settings.maxFacts(), settings.maxTier());
    }

    private static MemoryStore inMemory(String namespace, MemoryConflictPolicy conflictPolicy) {
        String trimmed = namespace == null ? "" : namespace.trim();
        if (trimmed.isEmpty()) {
            return new InMemoryMemoryStore(conflictPolicy);
        }
        return new InMemoryMemoryStore(
                conflictPolicy,
                MemoryStoreState.shared(trimmed));
    }

    static ProvenanceStore provenanceStore(boolean enabled, String backend,
                                           boolean memoryMode, DataSource dataSource) {
        if (!enabled) return null; // NoOpProvenanceStore via ExtensionPorts default
        String normalized = backend == null ? "auto" : backend.trim().toLowerCase();
        ProvenanceStoreFactory factory = null;
        for (ProvenanceStoreFactory candidate : AddonLoader.load(ProvenanceStoreFactory.class)) {
            if (candidate != null && candidate.enabled()) {
                factory = candidate;
                break;
            }
        }
        if (factory == null) {
            LOG.warning("Provenance addon not present; provenance disabled");
            return null;
        }
        try {
            return factory.create(normalized, memoryMode, dataSource);
        } catch (RuntimeException e) {
            LOG.warning("Provenance store creation failed: " + e.getMessage());
            return null;
        }
    }

    static DataPolicy dataPolicy(boolean enabled, String rulesPath) {
        if (!enabled) return null; // NoOpDataPolicy via ExtensionPorts default
        String path = rulesPath == null ? "" : rulesPath;
        if (path.isBlank()) return NoOpDataPolicy.INSTANCE;
        try {
            return DataPolicyRules.load(Path.of(path));
        } catch (RuntimeException e) {
            LOG.warning("DataPolicy rules load failed: " + e.getMessage());
            return NoOpDataPolicy.INSTANCE;
        }
    }

    static DecisionModel decisionModel(boolean enabled, String baseUrl, String model,
                                       String apiKey, int timeoutSeconds, int maxRetries) {
        if (!enabled) return new NoOpDecisionModel();
        return new TypeSafeDecisionAdapter(baseUrl, model, apiKey, timeoutSeconds, maxRetries);
    }
}
