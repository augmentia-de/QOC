package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DefaultNodeDispatcherDefaultsTest {

    private static WorkflowDefinition.Node node(String type, Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, null);
        return new WorkflowDefinition.Node("n1", type, new WorkflowDefinition.Point(0, 0), data);
    }

    private static WorkflowDefinition definition(WorkflowDefinition.Node node) {
        return new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(node), List.of(), List.of(), "owner", "");
    }

    private static NodeTypeCatalog catalog(String handler) {
        NodeRegistry registry = NodeRegistry.empty();
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("args", Map.of("method", "POST", "url", "https://example.test"));
        registry.register(new NodeDescriptor("node_preset", "deterministic", "Preset", "",
                null, null, null, List.of(), handler, defaults, List.of(), 1, true, false), false);
        return new NodeTypeCatalog(registry);
    }

    @Test
    void dispatchesDescriptorHandlerAndAppliesDefaults() {
        AtomicReference<WorkflowDefinition.Node> seen = new AtomicReference<>();
        NodeContributor contributor = new NodeContributor() {
            @Override
            public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
                dispatcher.registerHandler("test_handler", (n, d, c, i) -> {
                    seen.set(n);
                    return new NodeResult("ok", null);
                });
            }
        };

        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                null, null, null, null,
                de.augmentia.oc.engine.core.model.Principal.anonymous(),
                "test", "start", catalog("test_handler"));
        dispatcher.registerContributor(contributor);

        WorkflowDefinition.Node n = node("node_preset", Map.of("amount", 7));
        NodeResult result = dispatcher.dispatch(n, definition(n), new WorkflowContext(), "input");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertNotNull(seen.get());
        assertEquals("POST", seen.get().data().args().get("method"));
        assertEquals(7, seen.get().data().args().get("amount"));
    }

    @Test
    void unknownDescriptorHandlerFailsDeterministically() {
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                null, null, null, null,
                de.augmentia.oc.engine.core.model.Principal.anonymous(),
                "test", "start", catalog("missing_handler"));

        WorkflowDefinition.Node n = node("node_preset", Map.of());
        NodeResult result = dispatcher.dispatch(n, definition(n), new WorkflowContext(), "input");

        assertEquals(NodeResult.Status.FAILED, result.status());
        assertEquals("UNKNOWN_NODE_HANDLER", result.structured().get("code"));
        assertTrue(result.text().contains("missing_handler"));
    }
}
