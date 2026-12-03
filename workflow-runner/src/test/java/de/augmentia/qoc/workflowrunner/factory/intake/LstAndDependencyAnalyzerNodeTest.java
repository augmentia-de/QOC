package de.augmentia.qoc.workflowrunner.factory.intake;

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

class LstAndDependencyAnalyzerNodeTest {

    @TempDir
    Path workspace;

    @Test
    void analyzesProjectImportsAndReportsCycles() throws Exception {
        Path root = workspace.resolve("src/main/java/com/example");
        Files.createDirectories(root.resolve("a"));
        Files.createDirectories(root.resolve("b"));
        Files.writeString(root.resolve("a/A.java"), """
                package com.example.a;
                import com.example.b.B;
                /** A comment that mentions a class to check. */
                public class A {}
                """);
        Files.writeString(root.resolve("b/B.java"), """
                package com.example.b;
                import com.example.a.A;
                public class B {}
                """);

        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "lst", "node_lst_and_dependency_analyzer", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "LST", "", false, "human", 3, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "", Map.of("workspace_path", workspace.toString()),
                        true, null, List.of(), false, List.of()));
        WorkflowContext ctx = new WorkflowContext();

        NodeResult result = new LstAndDependencyAnalyzerNode().handle(node, null, ctx, "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("ANALYZED", result.structured().get("status"));
        Map<?, ?> graph = (Map<?, ?>) result.structured().get("partial_dependency_graph");
        List<?> nodes = (List<?>) graph.get("nodes");
        assertEquals(2, nodes.size());
        assertEquals(2, ((List<?>) graph.get("edges")).size());
        assertTrue(nodes.stream()
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .anyMatch(n -> "com.example.a.A".equals(n.get("id"))));
        assertTrue(nodes.stream()
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .noneMatch(n -> "com.example.a.to".equals(n.get("id"))));
        assertTrue(((List<?>) result.structured().get("circular_dependencies")).size() >= 1);
    }

    @Test
    void missingWorkspaceIsAnExplicitBuildEnvironmentFailure() {
        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "lst", "node_lst_and_dependency_analyzer", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "LST", "", false, "human", 3, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "",
                        Map.of("workspace_path", workspace.resolve("missing").toString()),
                        true, null, List.of(), false, List.of()));
        WorkflowContext ctx = new WorkflowContext();

        NodeResult result = new LstAndDependencyAnalyzerNode().handle(node, null, ctx, "");

        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("BUILD_ENV_BROKEN", result.structured().get("status"));
    }
}
