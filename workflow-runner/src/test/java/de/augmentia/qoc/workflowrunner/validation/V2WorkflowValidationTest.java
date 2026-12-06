package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryLoader;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Validates the V2 workflows with the external node registry and the agent
 * files next to it.
 *
 * <p>Uses {@link GraphCompiler#validateForExecution} because the runnable
 * workflows use the runtime circuit breaker to bound revision cycles such as
 * {@code tests -> fast-probe -> tests}. Strict authoring mode additionally
 * requires a static loop/HITL anchor on every cycle; that is an authoring
 * concern, not a runtime requirement.</p>
 */
class V2WorkflowValidationTest {

    private static final String[] WORKFLOW_DIRS = {
            "../../qoc-config/workflows",
            "qoc-config/workflows",
            "/data/qoc-config/workflows"
    };

    private static final String[] CONFIG_DIRS = {
            "../../qoc-config",
            "qoc-config",
            "/data/qoc-config"
    };

    private static final List<String> V2_WORKFLOWS = List.of(
            "wf_greenfield_v2.json",
            "wf_brownfield_extension_v2.json");

    private static Path findWorkflowDir() {
        for (String candidate : WORKFLOW_DIRS) {
            Path dir = Path.of(candidate);
            if (Files.isDirectory(dir)) return dir;
        }
        return null;
    }

    private static Path findConfigDir() {
        for (String candidate : CONFIG_DIRS) {
            Path dir = Path.of(candidate);
            if (Files.isDirectory(dir.resolve("registries"))) return dir;
        }
        return null;
    }

    @Test
    void v2WorkflowsValidateWithRegistryAndAgentFiles() throws Exception {
        Path workflowDir = findWorkflowDir();
        Path configDir = findConfigDir();
        assumeTrue(workflowDir != null, "qoc-config/workflows not found");
        assumeTrue(configDir != null, "qoc-config not found");

        NodeRegistry registry = NodeRegistryLoader.load(FactoryData.of(configDir));
        assumeTrue(registry.size() > 0, "node registry is empty");
        de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog catalog =
                new de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog(registry);

        Set<String> agentIds = new HashSet<>();
        Path agentsDir = configDir.resolve("agents");
        if (Files.isDirectory(agentsDir)) {
            try (Stream<Path> files = Files.list(agentsDir)) {
                files.filter(path -> path.getFileName().toString().endsWith(".json"))
                        .forEach(path -> {
                            String name = path.getFileName().toString();
                            agentIds.add(name.substring(0, name.length() - ".json".length()));
                        });
            }
        }

        for (String workflowName : V2_WORKFLOWS) {
            Path file = workflowDir.resolve(workflowName);
            assumeTrue(Files.isRegularFile(file), workflowName + " not found");

            WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
            assertNotNull(def);
            assertTrue(def.id().endsWith("_v2"), "unexpected workflow id: " + def.id());

            GraphCompiler.ValidationResult result = GraphCompiler.validateForExecution(def, agentIds, catalog);
            assertTrue(result.valid(), () -> workflowName + ": " + result.errors());

            for (WorkflowDefinition.Node node : def.nodes()) {
                assertTrue(GraphCompiler.validNodeTypes(catalog).contains(node.type()),
                        "node type is not registered: " + node.type());
            }
        }
    }
}
