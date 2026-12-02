package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regression tests for nested workflow inlining. */
class SubWorkflowExpanderTest {

    private static WorkflowDefinition.Node node(String id, String type, WorkflowDefinition.NodeData data) {
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0), data);
    }

    private static WorkflowDefinition.NodeData data(String title, Map<String, Object> args,
                                                    List<WorkflowDefinition.Branch> branches,
                                                    String defaultTarget, List<String> contextRefs) {
        return new WorkflowDefinition.NodeData(
                title, "", false, "human", 3, "", List.of(), "all", null,
                branches, defaultTarget, "", null, "", "", args, true,
                null, contextRefs, false, List.of());
    }

    @Test
    void prefixesConditionsTemplatesAndInheritedArgs() {
        InMemoryWorkflowStore store = new InMemoryWorkflowStore();

        WorkflowDefinition child = new WorkflowDefinition(
                "child", "Child", "1.0.0", "draft",
                List.of(
                        node("start", "start", data("Start", Map.of(), List.of(), "", List.of())),
                        node("worker", "agent", data("Worker",
                                Map.of("path", "${worker.output.filename}"), List.of(), "", List.of())),
                        node("choice", "decision", data("Choice", Map.of(),
                                List.of(new WorkflowDefinition.Branch("ok",
                                        "worker.output.outcome == 'OK'", "end")), "end", List.of())),
                        node("end", "end", data("End", Map.of(), List.of(), "", List.of())),
                        node("end_failed", "end", data("Failed", Map.of(), List.of(), "", List.of()))),
                List.of(
                        new WorkflowDefinition.Edge("e1", "start", "worker", "default", ""),
                        new WorkflowDefinition.Edge("e2", "worker", "choice", "default", ""),
                        new WorkflowDefinition.Edge("e3", "choice", "end", "default",
                                "worker.output.outcome == 'OK'"),
                        new WorkflowDefinition.Edge("e4", "choice", "end_failed", "default",
                                "worker.output.outcome != 'OK'")),
                List.of(), "factory", "", null);
        store.save("child", child);

        WorkflowDefinition parent = new WorkflowDefinition(
                "parent", "Parent", "1.0.0", "draft",
                List.of(
                        node("start", "start", data("Start", Map.of(), List.of(), "", List.of())),
                        node("sub", "subworkflow", new WorkflowDefinition.NodeData(
                                "Sub", "", false, "human", 1, "", List.of(), "all", null,
                                List.of(), "", "child", null, "", "",
                                Map.of("input", "TASK", "workspace_path", "/tmp/ws",
                                        "service_name", "payment"), true,
                                null, List.of(), false, List.of())),
                        node("end", "end", data("End", Map.of(), List.of(), "", List.of())),
                        node("end_failed", "end", data("Failed", Map.of(), List.of(), "", List.of()))),
                List.of(
                        new WorkflowDefinition.Edge("p1", "start", "sub", "default", ""),
                        new WorkflowDefinition.Edge("p2", "sub", "end", "default", "")),
                List.of(), "factory", "", Map.of("type", "object", "required", List.of("workspace")));

        WorkflowDefinition expanded = new SubWorkflowExpander(store).expand(parent);
        assertEquals(Map.of("type", "object", "required", List.of("workspace")),
                expanded.inputSchema(), "expansion must preserve the root input schema");

        WorkflowDefinition.Node worker = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub/worker")).findFirst().orElse(null);
        assertNotNull(worker);
        assertEquals("${sub/worker.output.filename}", worker.data().args().get("path"));
        assertEquals("/tmp/ws", worker.data().args().get("workspace_path"));
        assertEquals("payment", worker.data().args().get("service_name"));

        WorkflowDefinition.Node start = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub/start")).findFirst().orElse(null);
        assertNotNull(start);
        assertEquals("TASK", start.data().args().get("input"));

        WorkflowDefinition.Edge decisionEdge = expanded.edges().stream()
                .filter(e -> e.source().equals("sub/choice") && e.target().equals("sub/end"))
                .findFirst().orElse(null);
        assertNotNull(decisionEdge);
        assertEquals("sub/worker.output.outcome == 'OK'", decisionEdge.condition());

        WorkflowDefinition.Node choice = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub/choice")).findFirst().orElse(null);
        assertNotNull(choice);
        assertEquals("sub/worker.output.outcome == 'OK'", choice.data().branches().get(0).condition());
        assertEquals("sub/end", choice.data().branches().get(0).target());
        assertTrue(expanded.edges().stream().anyMatch(e -> e.target().equals("sub/end")));
        // Alternate end nodes must inherit the parent's outgoing edges.
        assertTrue(expanded.edges().stream().anyMatch(e ->
                        e.source().equals("sub/end_failed") && e.target().equals("end")),
                "alternate sub-workflow end must route to the parent target");
    }
}
