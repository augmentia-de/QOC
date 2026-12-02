package de.augmentia.qoc.workflowrunner.factory.context;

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

class ProjectContextWriterNodeTest {

    @TempDir
    Path workspace;

    @Test
    void rendersDefaultTemplateAndEchoesSpec() throws Exception {
        Files.createDirectories(workspace.resolve("docs"));
        Files.writeString(workspace.resolve("docs/spec.md"), "# Payment\n\nAuthorize payments.");

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("workspace_path", workspace.toString());
        args.put("spec_path", "docs/spec.md");
        args.put("template_id", "project-default");
        args.put("output_path", "AGENTS.md");
        args.put("mode", "CREATE_OR_UPDATE");

        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "AGENTS.md", "", false, "human", 1, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, true, null, List.of(), false, List.of());
        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "write_agents", "node_project_context_writer",
                new WorkflowDefinition.Point(0, 0), data);

        NodeResult result = new ProjectContextWriterNode().handle(node, null, new WorkflowContext(), "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertTrue(Files.exists(workspace.resolve("AGENTS.md")));
        String agents = Files.readString(workspace.resolve("AGENTS.md"));
        assertTrue(agents.contains("## 1. Zweck"));
        assertTrue(agents.contains("## 7. Pointer"));
        assertEquals("# Payment\n\nAuthorize payments.", result.structured().get("spec"));
    }
}
