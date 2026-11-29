package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot;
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

class GateTestIntegrityTest {

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate1", "gate_test_integrity",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passWhenNothingChanged(@TempDir Path workspace) throws Exception {
        Path testDir = Files.createDirectories(workspace.resolve("src/test/java"));
        Files.writeString(testDir.resolve("FooTest.java"), "class FooTest { @org.junit.jupiter.api.Test void t() {} }");
        new TestIntegritySnapshot().snapshot(workspace, List.of("src/test"));

        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateTestIntegrity().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", String.valueOf(result.structured().get("gate_status")));
    }

    @Test
    void failsWhenTestFileModified(@TempDir Path workspace) throws Exception {
        Path testDir = Files.createDirectories(workspace.resolve("src/test/java"));
        Files.writeString(testDir.resolve("FooTest.java"), "class FooTest { @org.junit.jupiter.api.Test void t() {} }");
        new TestIntegritySnapshot().snapshot(workspace, List.of("src/test"));
        Files.writeString(testDir.resolve("FooTest.java"), "class FooTest { @org.junit.jupiter.api.Test void t() {} // changed }");

        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateTestIntegrity().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_REWARD_HACKING_DETECTED", result.structured().get("gate_status"));
    }

    @Test
    void failsWhenBaselineMissing(@TempDir Path workspace) throws Exception {
        Files.createDirectories(workspace.resolve("src/test/java"));
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateTestIntegrity().handle(node(workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_BASELINE_MISSING", result.structured().get("gate_status"));
    }
}