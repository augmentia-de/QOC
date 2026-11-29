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

class GateCompileAndUnitTest {

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate2", "gate_compile_and_unit",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void passWhenCommandSucceeds(@TempDir Path workspace) throws Exception {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateCompileAndUnit().handle(node(workspace, Map.of("command", "true")), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PASS", result.structured().get("gate_status"));
    }

    @Test
    void failCompileWhenCommandFailsWithCompilerError(@TempDir Path workspace) throws Exception {
        String cmd = "echo 'Foo.java:10: error: cannot find symbol' ; exit 1";
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateCompileAndUnit().handle(node(workspace, Map.of("command", cmd)), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_COMPILE", result.structured().get("gate_status"));
    }

    @Test
    void failUnitWhenSurefireReportsFailures(@TempDir Path workspace) throws Exception {
        Path reports = Files.createDirectories(workspace.resolve("target/surefire-reports"));
        Files.writeString(reports.resolve("TEST-Foo.xml"),
                "<testsuite tests=\"2\" failures=\"1\" errors=\"0\" skipped=\"0\"><testcase classname=\"Foo\" name=\"bar\"><failure message=\"boom\"/></testcase></testsuite>");
        String cmd = "exit 0";
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateCompileAndUnit().handle(node(workspace, Map.of("command", cmd)), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("FAIL_UNIT_TEST", result.structured().get("gate_status"));
    }

    @Test
    void timeoutWhenCommandHangs(@TempDir Path workspace) throws Exception {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new GateCompileAndUnit().handle(node(workspace, Map.of("command", "sleep 5", "timeout_seconds", 1)), def, ctx, "{}");
        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("TIMEOUT", result.structured().get("gate_status"));
    }
}