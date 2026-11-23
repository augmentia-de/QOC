package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GatePersistenceAndIntegrationTest {

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate3", "gate_persistence_and_integration",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passWhenAllOptionalChecksSkipped(@TempDir Path workspace) throws Exception {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GatePersistenceAndIntegration().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", result.structured().get("gate_status"));
    }

    @Test
    void failsOnNPlusOne(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("query_counts", Map.of("op1", 10), "max_queries_per_operation", 5);
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GatePersistenceAndIntegration().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_N_PLUS_ONE_THRESHOLD", result.structured().get("gate_status"));
    }

    @Test
    void failsWhenFlywayCommandFails(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("flyway_command", "false");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GatePersistenceAndIntegration().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_SCHEMA_MIGRATION", result.structured().get("gate_status"));
    }

    @Test
    void failsWhenIntegrationCommandFails(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("integration_test_command", "false");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GatePersistenceAndIntegration().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_INTEGRATION_TEST", result.structured().get("gate_status"));
    }
}