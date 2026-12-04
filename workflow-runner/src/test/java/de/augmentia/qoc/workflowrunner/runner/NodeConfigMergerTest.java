package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NodeConfigMergerTest {

    private static WorkflowDefinition.NodeData data(Map<String, Object> args, String mcpServer, String mcpTool) {
        return new WorkflowDefinition.NodeData("", "", false, "human", 3, "", List.of(), "all",
                null, List.of(), "", "", null, mcpServer, mcpTool, args, null);
    }

    private static NodeDescriptor descriptor(Map<String, Object> defaults) {
        return new NodeDescriptor("node_preset", "deterministic", "Preset", "",
                null, null, null, List.of(), "rest_call", defaults, List.of(), 1, true, false);
    }

    @Test
    void mergesDefaultsAndLetsInstanceWin() {
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-Default", "yes");
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("args", Map.of(
                "method", "POST",
                "headers", headers,
                "amount", 1));
        defaults.put("mcpServer", "builtin");
        defaults.put("mcpTool", "hash_checker");

        Map<String, Object> instanceArgs = new LinkedHashMap<>();
        instanceArgs.put("amount", 42);
        instanceArgs.put("headers", Map.of("X-Instance", "yes"));
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("n1", "node_preset",
                new WorkflowDefinition.Point(0, 0), data(instanceArgs, "", ""));

        WorkflowDefinition.Node effective = NodeConfigMerger.apply(node, descriptor(defaults));

        assertEquals(42, effective.data().args().get("amount"));
        assertEquals("POST", effective.data().args().get("method"));
        Object mergedHeaders = effective.data().args().get("headers");
        assertTrue(mergedHeaders instanceof Map<?, ?>);
        assertEquals("application/json", ((Map<?, ?>) mergedHeaders).get("Content-Type"));
        assertEquals("yes", ((Map<?, ?>) mergedHeaders).get("X-Instance"));
        assertEquals("builtin", effective.data().mcpServer());
        assertEquals("hash_checker", effective.data().mcpTool());
    }

    @Test
    void instanceMcpFieldsWinOverDefaults() {
        Map<String, Object> defaults = Map.of(
                "mcpServer", "builtin",
                "mcpTool", "hash_checker");
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("n1", "node_mcp",
                new WorkflowDefinition.Point(0, 0), data(Map.of(), "remote", "custom"));

        WorkflowDefinition.Node effective = NodeConfigMerger.apply(node, descriptor(defaults));

        assertEquals("remote", effective.data().mcpServer());
        assertEquals("custom", effective.data().mcpTool());
    }
}
