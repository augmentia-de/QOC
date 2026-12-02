package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryLoader;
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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Every node declared in the official registry must have a handler in the
 * production dispatcher. The all-nodes workflow is only meaningful when this
 * holds for both built-in and utility nodes.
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
    void everyRegisteredNodeHasAHandler() throws Exception {
        Path cfg = findConfigDir();
        assumeTrue(cfg != null, "qoc-config not found");

        NodeRegistry registry = NodeRegistryLoader.load(FactoryData.of(cfg));
        NodeRegistry previous = GraphCompiler.nodeRegistry();
        GraphCompiler.useNodeRegistry(registry);
        try {
            DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null);
            Set<String> expected = new LinkedHashSet<>(registry.ids());
            expected.addAll(new BuiltInNodeContributor().contributedNodeIds());

            Set<String> registered = dispatcher.registeredNodeTypes();
            List<String> missing = new ArrayList<>();
            for (String type : expected) if (!registered.contains(type)) missing.add(type);
            assertTrue(missing.isEmpty(),
                    "registered node types without a handler: " + missing);
        } finally {
            GraphCompiler.useNodeRegistry(previous);
        }
    }
}
