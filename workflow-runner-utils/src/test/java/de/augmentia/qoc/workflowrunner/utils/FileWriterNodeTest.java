package de.augmentia.qoc.workflowrunner.utils;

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

/** Regression tests for the file-writer node. */
class FileWriterNodeTest {

    @TempDir
    Path tempDir;

    private static WorkflowDefinition.Node node(Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "writer", "", false, "human", 1, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, true,
                null, List.of(), false, List.of());
        return new WorkflowDefinition.Node("write", "node_file_writer",
                new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void resolvesPlaceholdersAndWritesRelativeToWorkspace() throws Exception {
        String previous = System.getProperty("engine.workspace");
        System.setProperty("engine.workspace", tempDir.toString());
        try {
            WorkflowContext ctx = new WorkflowContext();
            ctx.setNodeOutput("interviewer", Map.of(
                    "filename", "payment-spec-V1.md",
                    "spec", "# Payment\n\nBody."));

            Map<String, Object> args = new LinkedHashMap<>();
            args.put("path", "docs/${interviewer.output.filename}");
            args.put("content", "${interviewer.output.spec}");

            NodeResult result = new FileWriterNode().handle(node(args), null, ctx, "ignored");

            assertEquals(NodeResult.Status.COMPLETED, result.status());
            Path written = tempDir.resolve("docs/payment-spec-V1.md");
            assertTrue(Files.exists(written));
            assertEquals("# Payment\n\nBody.", Files.readString(written));
        } finally {
            if (previous == null) System.clearProperty("engine.workspace");
            else System.setProperty("engine.workspace", previous);
        }
    }

    @Test
    void rejectsPathTraversalOutsideWorkspace() {
        String previous = System.getProperty("engine.workspace");
        System.setProperty("engine.workspace", tempDir.toString());
        try {
            Map<String, Object> args = Map.of("path", "../escape.txt", "content", "x");
            NodeResult result = new FileWriterNode().handle(node(args), null, new WorkflowContext(), "");
            assertEquals(NodeResult.Status.FAILED, result.status());
        } finally {
            if (previous == null) System.clearProperty("engine.workspace");
            else System.setProperty("engine.workspace", previous);
        }
    }
}
