package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Owns the live node-type catalog for this Quarkus host.
 *
 * <p>The catalog is a read-mostly immutable snapshot. A reload builds and
 * validates a new snapshot, then swaps it atomically. Running workflows keep
 * the snapshot they received when their executor was constructed.</p>
 */
@ApplicationScoped
public class NodeTypeCatalogService {

    private static final Logger LOG = Logger.getLogger(NodeTypeCatalogService.class);

    @Inject
    WorkflowDefinitionStore store;

    @ConfigProperty(name = "engine.factory.data-dir", defaultValue = "./qoc-config")
    String factoryDataDir;

    @ConfigProperty(name = "engine.registry.node.path")
    java.util.Optional<String> nodeRegistryPath;

    /** Generic descriptor contributors (for example the optional team nodes). */
    @Inject
    Instance<NodeRegistryContributor> registryContributors;

    /** Generic handler contributors; used for handler coverage, not registration. */
    @Inject
    Instance<NodeContributor> handlerContributors;

    private volatile NodeTypeCatalog current;
    private volatile List<String> warnings = List.of();
    private volatile Set<String> knownHandlers;

    /** The catalog in effect; loaded lazily on first use. */
    public synchronized NodeTypeCatalog current() {
        if (current == null) {
            current = merge(loadSafe());
        }
        return current;
    }

    /**
     * Merges the descriptor contributors into a base catalog. The base registry
     * is additive: contributed IDs never remove built-ins.
     */
    private NodeTypeCatalog merge(NodeTypeCatalog base) {
        if (registryContributors == null) return base;
        NodeRegistry merged = base.registry();
        boolean changed = false;
        for (NodeRegistryContributor contributor : registryContributors) {
            try {
                NodeRegistry extra = contributor.registry();
                if (extra != null && extra.size() > 0) {
                    merged = merged.mergedWith(extra, true);
                    changed = true;
                }
            } catch (RuntimeException e) {
                LOG.warnf("Node registry contributor failed: %s", e.getMessage());
            }
        }
        return changed ? new NodeTypeCatalog(merged) : base;
    }

    /** Adds descriptors at runtime and invalidates the handler cache. */
    public synchronized void mergeRegistry(NodeRegistry extra) {
        if (extra == null || extra.size() == 0) return;
        current = new NodeTypeCatalog(current().registry().mergedWith(extra, true));
        invalidateHandlers();
    }

    /** Drops the cached handler set so new contributors become visible. */
    public void invalidateHandlers() {
        knownHandlers = null;
    }

    /** Last warnings (missing optional handlers and warn-mode conflicts). */
    public List<String> warnings() {
        return warnings;
    }

    /**
     * Reloads the catalog from disk.
     *
     * @param strict when true, a conflict with a stored workflow rejects the
     *               reload; when false it is returned as a warning and the new
     *               catalog is installed anyway
     */
    public synchronized ReloadResult reload(boolean strict) {
        NodeTypeCatalog next;
        try {
            next = NodeTypeCatalogLoader.load(FactoryData.of(dataDir()), explicitPath());
        } catch (RuntimeException e) {
            String message = "Node type catalog could not be loaded: " + e.getMessage();
            LOG.warn(message);
            return new ReloadResult(false, currentSize(), currentAliasCount(),
                    List.of(message), List.of(message));
        }

        next = merge(next);
        Set<String> handlers = knownHandlers();
        List<String> missingHandlers = next.missingHandlers(handlers);
        List<String> conflicts = conflicts(next, handlers);
        List<String> nextWarnings = new ArrayList<>(missingHandlers);
        if (!strict) nextWarnings.addAll(conflicts);

        if (strict && !conflicts.isEmpty()) {
            warnings = List.copyOf(nextWarnings);
            return new ReloadResult(false, next.size(), next.aliasMap().size(),
                    List.copyOf(nextWarnings), List.copyOf(conflicts));
        }

        current = next;
        warnings = List.copyOf(nextWarnings);
        LOG.infof("Node type catalog reloaded: %d types, %d aliases, %d conflicts",
                next.size(), next.aliasMap().size(), conflicts.size());
        return new ReloadResult(true, next.size(), next.aliasMap().size(),
                List.copyOf(nextWarnings), List.copyOf(conflicts));
    }

    private NodeTypeCatalog loadSafe() {
        try {
            NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dataDir()), explicitPath());
            List<String> missing = catalog.missingHandlers(knownHandlers());
            if (!missing.isEmpty()) {
                warnings = List.copyOf(missing);
                LOG.warnf("Node descriptors without a handler: %s", missing);
            }
            LOG.infof("Node type catalog loaded: %d types, %d aliases",
                    catalog.size(), catalog.aliasMap().size());
            return catalog;
        } catch (RuntimeException e) {
            LOG.warnf("Node type catalog not installed: %s", e.getMessage());
            warnings = List.of(e.getMessage());
            return NodeTypeCatalog.empty();
        }
    }

    private Path dataDir() {
        return Path.of(factoryDataDir == null || factoryDataDir.isBlank()
                ? "./qoc-config" : factoryDataDir.trim());
    }

    private Path explicitPath() {
        return nodeRegistryPath == null || nodeRegistryPath.isEmpty()
                ? null : Path.of(nodeRegistryPath.get().trim());
    }

    private Set<String> knownHandlers() {
        if (knownHandlers == null) {
            knownHandlers = DefaultNodeDispatcher.knownHandlerTypes(handlerContributors);
        }
        return knownHandlers;
    }

    private List<String> conflicts(NodeTypeCatalog next, Set<String> handlers) {
        List<String> conflicts = new ArrayList<>();
        if (store == null) return conflicts;
        Set<String> validTypes = GraphCompiler.validNodeTypes(next);
        for (String workflowId : store.list()) {
            WorkflowDefinition def = store.get(workflowId);
            if (def == null || def.nodes() == null) continue;
            for (WorkflowDefinition.Node node : def.nodes()) {
                if (!validTypes.contains(node.type())) {
                    conflicts.add("workflow '" + workflowId + "' node '" + node.id()
                            + "' uses removed node type '" + node.type() + "'");
                    continue;
                }
                String handler = next.handlerOf(node.type()).orElse(next.resolve(node.type()));
                if (!handlers.isEmpty() && !handlers.contains(handler)) {
                    conflicts.add("workflow '" + workflowId + "' node '" + node.id()
                            + "' uses handler '" + handler + "' which is not available");
                }
            }
        }
        return conflicts;
    }

    private int currentSize() {
        return current == null ? 0 : current.size();
    }

    private int currentAliasCount() {
        return current == null ? 0 : current.aliasMap().size();
    }

    public record ReloadResult(
            boolean reloaded,
            int nodeTypes,
            int aliases,
            List<String> warnings,
            List<String> conflicts
    ) {
        public ReloadResult {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }
    }
}
