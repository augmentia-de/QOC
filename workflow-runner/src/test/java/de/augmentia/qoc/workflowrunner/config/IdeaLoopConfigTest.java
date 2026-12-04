package de.augmentia.qoc.workflowrunner.config;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the idea-loop configuration in the shared {@code qoc-config} bundle
 * and in the standalone {@code idea-loop-app}. Both must stay executable with
 * the agents and the node registry that ship next to them.
 */
class IdeaLoopConfigTest {

    @Test
    void qocConfigWorkflowIsExecutable() throws Exception {
        Path config = qocConfigRoot();
        assertExecutable(config.resolve("workflows/wf_idea_loop.json"),
                config.resolve("agents"),
                config.resolve("registries/node_registry.yaml"));
    }

    @Test
    void ideaLoopAppWorkflowIsExecutable() throws Exception {
        Path app = ideaLoopAppRoot();
        assertExecutable(app.resolve("config/workflows/wf_idea_loop.json"),
                app.resolve("config/agents"),
                app.resolve("config/registries/node_registry.yaml"));
    }

    private static void assertExecutable(Path workflowFile, Path agentsDir, Path registryFile)
            throws Exception {
        NodeRegistry registry = NodeRegistry.load(registryFile);
        WorkflowDefinition workflow = WorkflowJson.read(Files.readString(workflowFile));
        Set<String> agentIds = agentIds(agentsDir);

        GraphCompiler.useNodeRegistry(registry);
        try {
            GraphCompiler.ValidationResult validation =
                    GraphCompiler.validateForExecution(workflow, agentIds);
            assertTrue(validation.valid(),
                    workflowFile + " must be executable, but validation failed: "
                            + validation.errors());
        } finally {
            GraphCompiler.useNodeRegistry(null);
        }
    }

    private static Set<String> agentIds(Path agentsDir) throws Exception {
        Set<String> ids = new LinkedHashSet<>();
        try (var files = Files.list(agentsDir)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList()) {
                WorkflowDefinition.Agent agent = WorkflowJson.mapper()
                        .readValue(file.toFile(), WorkflowDefinition.Agent.class);
                ids.add(agent.id());
            }
        }
        return ids;
    }

    private static Path qocConfigRoot() {
        return findDirectory("../../qoc-config", "qoc-config", "/data/qoc-config");
    }

    private static Path ideaLoopAppRoot() {
        return findDirectory("../idea-loop-app", "idea-loop-app");
    }

    private static Path findDirectory(String... candidates) {
        for (String candidate : candidates) {
            Path path = Path.of(candidate);
            if (Files.isDirectory(path)) return path;
        }
        throw new IllegalStateException("Directory not found: " + List.of(candidates));
    }
}
