package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ForkJoinNodeTest {

    @Test
    void forkBranchesAreExecutedSequentiallyAndAdvanceAtJoin() {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(node("fork", "fork"), node("a", "end"), node("b", "end"), node("join", "join")),
                List.of(edge("e1", "fork", "a"), edge("e2", "fork", "b"),
                        edge("e3", "a", "join"), edge("e4", "b", "join")),
                List.of(), "", "");
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                null, null, null, null, Principal.anonymous(), "cache", "start", NodeTypeCatalog.empty());
        WorkflowContext ctx = new WorkflowContext();

        dispatcher.handleFork(node("fork", "fork"), def, ctx, "input");
        assertEquals("a", ctx.getState("nextNode"));
        assertEquals(List.of("b"), ctx.getState("_forkQueue"));

        dispatcher.handleJoin(node("join", "join"), def, ctx, "input");
        assertEquals("b", ctx.getState("nextNode"));
        assertEquals(List.of(), ctx.getState("_forkQueue"));

        dispatcher.handleJoin(node("join", "join"), def, ctx, "input");
        assertEquals(List.of(), ctx.getState("_forkQueue"));
    }

    private static WorkflowDefinition.Node node(String id, String type) {
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(id, "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", java.util.Map.of(), null));
    }

    private static WorkflowDefinition.Edge edge(String id, String source, String target) {
        return new WorkflowDefinition.Edge(id, source, target, "default", "");
    }
}
