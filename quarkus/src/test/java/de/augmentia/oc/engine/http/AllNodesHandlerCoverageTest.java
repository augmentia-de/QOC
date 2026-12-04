package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader;
import de.augmentia.qoc.workflowrunner.runner.BuiltInNodeContributor;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Every node declared in the official catalog must have a handler in the
 * production dispatcher. The all-nodes workflow is only meaningful when this
 * holds for built-in, utility and configured preset nodes.
 */
class AllNodesHandlerCoverageTest {

    private static final String[] CONFIG_DIRS = {
            "../qoc-config",
            "qoc-config",
            "../../qoc-config",
            "/data/qoc-config"
    };

    private static Path findConfigDir() {
        for (String path : CONFIG_DIRS) {
            Path dir = Path.of(path);
            if (Files.isDirectory(dir.resolve("registries"))) return dir;
        }
        return null;
    }

    @Test
    void everyRegisteredNodeHasAHandler() {
        Path cfg = findConfigDir();
        assumeTrue(cfg != null, "qoc-config not found");

        NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(cfg), null);
        NodeTypeCatalog previous = GraphCompiler.nodeTypeCatalog();
        GraphCompiler.useNodeCatalog(catalog);
        try {
            DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null);
            Set<String> expected = new LinkedHashSet<>(catalog.ids());
            expected.addAll(new BuiltInNodeContributor().contributedNodeIds());

            Set<String> registered = dispatcher.registeredNodeTypes();
            List<String> missing = new ArrayList<>();
            for (String type : expected) if (!registered.contains(type)) missing.add(type);
            assertTrue(missing.isEmpty(),
                    "registered node types without a handler: " + missing);

            Set<String> handlers = DefaultNodeDispatcher.knownHandlerTypes();
            assertFalse(handlers.isEmpty(), "production handler catalogue must not be empty");
            List<String> missingHandlers = catalog.missingHandlers(handlers);
            assertTrue(missingHandlers.isEmpty(),
                    "node descriptors reference missing handlers: " + missingHandlers);
        } finally {
            GraphCompiler.useNodeCatalog(previous);
        }
    }
}
