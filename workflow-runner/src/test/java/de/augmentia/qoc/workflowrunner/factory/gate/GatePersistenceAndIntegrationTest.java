package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatePersistenceAndIntegrationTest {

    @TempDir
    Path workspace;

    private static WorkflowDefinition.Node node(Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "gate3", "", false, "human", 1, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, true, null, List.of(), false, List.of());
        return new WorkflowDefinition.Node("gate3", "node_gate_persistence_and_integration",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passesWithStaticSqlCheckWhenNoFlywayCommandIsConfigured() throws Exception {
        Path dir = workspace.resolve("src/main/resources/db/migration");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("V1__create_x.sql"), "CREATE TABLE x (id UUID PRIMARY KEY);\n");

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("workspace_path", workspace.toString());
        args.put("require_flyway", true);
        args.put("integration_test_command", "true");

        NodeResult result = new GatePersistenceAndIntegration().handle(
                node(args), null, new WorkflowContext(), "");

        assertEquals(NodeResult.Status.COMPLETED, result.status(),
                result.text() + " | " + result.structured());
        assertEquals("PASS", result.structured().get("gate_status"));
    }

    @Test
    void ignoresPlaceholderOnlyMigration() throws Exception {
        Path dir = workspace.resolve("src/main/resources/db/migration");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("V1__create_x.sql"), "# Contract artifact\n# Generated\n");

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("workspace_path", workspace.toString());
        args.put("require_flyway", true);
        args.put("integration_test_command", "true");

        NodeResult result = new GatePersistenceAndIntegration().handle(
                node(args), null, new WorkflowContext(), "");

        assertEquals(NodeResult.Status.COMPLETED, result.status(),
                "a placeholder is not a migration and must not fail the gate: " + result.structured());
        assertEquals("PASS", result.structured().get("gate_status"));
    }
}
