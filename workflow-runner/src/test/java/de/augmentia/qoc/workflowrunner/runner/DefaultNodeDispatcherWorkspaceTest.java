package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultNodeDispatcherWorkspaceTest {

    @TempDir
    Path workspace;

    @Test
    void deterministicNodesUseTheRunWorkspaceOverride() throws Exception {
        Path testFile = workspace.resolve("src/test/java/com/example/ExampleTest.java");
        Files.createDirectories(testFile.getParent());
        Files.writeString(testFile, "class ExampleTest {}");

        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "snapshot", "node_test_integrity_snapshot", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "Snapshot", "", false, "human", 3, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "",
                        Map.of("baseline_path", "baseline.json"), true, null, List.of(), false, List.of()));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("_mcpOverrides", Map.of("workspace_path", workspace.toString()));

        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null);
        NodeResult result = dispatcher.handleTestIntegritySnapshot(node, null, ctx, "{}");

        assertEquals("SNAPSHOT_CREATED", result.structured().get("outcome"));
        assertTrue(Files.isRegularFile(workspace.resolve("baseline.json")),
                "baseline must be written into the run workspace, not ENGINE_WORKSPACE");
    }
}
