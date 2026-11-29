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

class GateArchitectureAndQualityTest {

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate5", "gate_architecture_and_quality",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passWhenNoIssues(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/main/java"));
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateArchitectureAndQuality().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", result.structured().get("gate_status"));
    }

    @Test
    void failOnEmptyCatchWhenForbidden(@TempDir Path workspace) throws Exception {
        Path src = Files.createDirectories(workspace.resolve("src/main/java"));
        Files.writeString(src.resolve("Foo.java"), "class Foo { void m(){ try{} catch(Exception e){} } }");
        Map<String, Object> args = Map.of("forbid_empty_catch_blocks", true);
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateArchitectureAndQuality().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_CLONE_OR_SMELL_REGRESSION", result.structured().get("gate_status"));
    }

    @Test
    void failWhenArchunitCommandFails(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/main/java"));
        Map<String, Object> args = Map.of("archunit_command", "false");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateArchitectureAndQuality().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_ARCHUNIT", result.structured().get("gate_status"));
    }
}