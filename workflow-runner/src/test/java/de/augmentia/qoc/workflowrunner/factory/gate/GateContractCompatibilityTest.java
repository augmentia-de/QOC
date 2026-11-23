package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GateContractCompatibilityTest {

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate4", "gate_contract_compatibility",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passWhenRoundtripOk(@TempDir Path workspace) throws Exception {
        Path json = workspace.resolve("dto.json");
        Files.writeString(json, "{\"name\":\"x\",\"age\":1}");
        Map<String, Object> args = Map.of("roundtrip_files", List.of("dto.json"));
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateContractCompatibility().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", result.structured().get("gate_status"));
    }

    @Test
    void failWhenOpenApiDiffFails(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("openapi_diff_command", "false");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateContractCompatibility().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_BREAKING_CONTRACT_CHANGE", result.structured().get("gate_status"));
    }

    @Test
    void skipWhenNoChecksConfigured(@TempDir Path workspace) throws Exception {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateContractCompatibility().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", result.structured().get("gate_status"));
    }
}