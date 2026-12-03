package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileReaderNodeTest {

    @TempDir
    Path workspace;

    @Test
    void resolvesRelativePathAgainstRunWorkspace() throws Exception {
        Files.createDirectories(workspace.resolve("all-tools"));
        Files.writeString(workspace.resolve("all-tools/input.txt"), "hello");

        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "read", "node_file_reader", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "Reader", "", false, "human", 1, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "",
                        Map.of("path", "all-tools/input.txt"), true,
                        null, List.of(), false, List.of()));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("_mcpOverrides", Map.of("workspace_path", workspace.toString()));

        NodeResult result = new FileReaderNode().handle(node, null, ctx, "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("SUCCESS", result.structured().get("status"));
        assertEquals("hello", result.structured().get("content"));
    }

    @Test
    void rejectsPathTraversalOutsideWorkspace() {
        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "read", "node_file_reader", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "Reader", "", false, "human", 1, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "",
                        Map.of("path", "../escape.txt"), true,
                        null, List.of(), false, List.of()));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("_mcpOverrides", Map.of("workspace_path", workspace.toString()));

        NodeResult result = new FileReaderNode().handle(node, null, ctx, "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("ERROR", result.structured().get("status"));
        assertTrue(String.valueOf(result.structured().get("message")).contains("escapes workspace"));
    }
}
