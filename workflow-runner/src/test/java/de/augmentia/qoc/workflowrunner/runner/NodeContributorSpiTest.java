package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeContributorSpiTest {

    private static WorkflowDefinition definition(WorkflowDefinition.Node node) {
        return new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(node), List.of(), List.of(), "owner", "");
    }

    private static WorkflowDefinition.Node node(String id, String type) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                id, "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", Map.of(), null);
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void serviceLoaderDiscoversEchoContributor() {
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null);
        WorkflowDefinition.Node node = node("echo-1", "echo");

        NodeResult result = dispatcher.dispatch(node, definition(node), new WorkflowContext(), "hello");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("hello", result.text());
        assertEquals("hello", result.structured().get("echo"));
    }

    @Test
    void explicitlyRegisteredContributorAddsNodeType() {
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null);
        dispatcher.registerContributor(new NodeContributor() {
            @Override
            public void register(NodeRegistry registry, NodeDispatcher d) {
                d.registerHandler("echo_explicit",
                        (n, def, ctx, input) -> new NodeResult("explicit:" + input, Map.of()));
            }
        });
        WorkflowDefinition.Node node = node("explicit-1", "echo_explicit");

        NodeResult result = dispatcher.dispatch(node, definition(node), new WorkflowContext(), "x");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("explicit:x", result.text());
    }

    @Test
    void disabledContributorIsSkipped() {
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null);
        dispatcher.registerContributor(new NodeContributor() {
            @Override
            public void register(NodeRegistry registry, NodeDispatcher d) {
                d.registerHandler("disabled_node", (n, def, ctx, input) -> new NodeResult("nope", Map.of()));
            }

            @Override
            public boolean enabled() {
                return false;
            }
        });
        WorkflowDefinition.Node node = node("disabled-1", "disabled_node");

        NodeResult result = dispatcher.dispatch(node, definition(node), new WorkflowContext(), "");

        assertEquals(NodeResult.Status.FAILED, result.status());
    }

    @Test
    void unknownNodeTypeFails() {
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null);
        WorkflowDefinition.Node node = node("unknown-1", "does_not_exist");

        NodeResult result = dispatcher.dispatch(node, definition(node), new WorkflowContext(), "");

        assertEquals(NodeResult.Status.FAILED, result.status());
        assertTrue(result.text().contains("Unknown node type"));
    }

    @Test
    void nodeContributorLivesInRegistryPackage() {
        assertEquals("de.augmentia.qoc.workflowrunner.registry",
                NodeContributor.class.getPackageName());
    }

    @Test
    void builtInStartStillWorksAfterContributorRefactor() {
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null);
        WorkflowDefinition.Node node = node("start-1", "start");

        NodeResult result = dispatcher.dispatch(node, definition(node), new WorkflowContext(), "go");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("go", result.text());
    }
}
