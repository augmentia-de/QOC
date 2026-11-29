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

class GateSecuritySupplyChainTest {

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate6", "gate_security_supply_chain",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passWhenClean(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/main/java"));
        Files.writeString(workspace.resolve("src/main/java/Foo.java"), "class Foo { }");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateSecuritySupplyChain().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", result.structured().get("gate_status"));
    }

    @Test
    void failOnSecret(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/main/java"));
        Files.writeString(workspace.resolve("src/main/java/Foo.java"),
                "class Foo { String k = \"AKIAIOSFODNN7EXAMPLE\"; }");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateSecuritySupplyChain().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_SECRET_DETECTED", result.structured().get("gate_status"));
    }

    @Test
    void failOnDisallowedLicense(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("licenses", List.of("GPL-3.0"));
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateSecuritySupplyChain().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_LICENSE", result.structured().get("gate_status"));
    }

    @Test
    void failWhenDependencyCheckFails(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/main/java"));
        Map<String, Object> args = Map.of("dependency_check_command", "false");
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateSecuritySupplyChain().handle(node(workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_CRITICAL_VULNERABILITY", result.structured().get("gate_status"));
    }
}