package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Applies descriptor defaults to a workflow node instance.
 *
 * <p>Only the configuration fields that generic handlers read are merged:
 * {@code args}/{@code mcpArgs}, {@code mcpServer} and {@code mcpTool}. Instance
 * values always win. Nested maps are merged recursively so a preset can define
 * default headers without forcing every workflow to repeat them.</p>
 */
public final class NodeConfigMerger {

    private NodeConfigMerger() {}

    public static WorkflowDefinition.Node apply(WorkflowDefinition.Node node,
                                                NodeDescriptor descriptor) {
        if (node == null || descriptor == null || descriptor.defaults().isEmpty()) return node;
        WorkflowDefinition.NodeData data = node.data();
        if (data == null) return node;

        Map<String, Object> defaults = descriptor.defaults();
        Map<String, Object> args = new LinkedHashMap<>();
        putArgs(args, defaults.get("args"));
        putArgs(args, defaults.get("mcpArgs"));
        deepMerge(args, data.args());

        String mcpServer = firstNonBlank(data.mcpServer(), string(defaults.get("mcpServer")));
        String mcpTool = firstNonBlank(data.mcpTool(), string(defaults.get("mcpTool")));

        WorkflowDefinition.NodeData merged = new WorkflowDefinition.NodeData(
                data.title(), data.agentRef(), data.requiresHumanApproval(), data.assignee(),
                data.maxIterations(), data.exitCondition(), data.bodySteps(), data.joinType(),
                data.joinN(), data.branches(), data.defaultTarget(), data.workflowRef(),
                data.responseSchema(), mcpServer, mcpTool, args, data.jsonOutput(),
                data.outputContract(), data.contextRefs(), data.strict(), data.verifyOnStop(),
                data.extraFields());

        return new WorkflowDefinition.Node(node.id(), node.type(), node.position(), merged);
    }

    /** Effective args used by validation as well as dispatch. */
    public static Map<String, Object> effectiveArgs(WorkflowDefinition.Node node,
                                                    NodeDescriptor descriptor) {
        WorkflowDefinition.Node effective = apply(node, descriptor);
        return effective.data() == null ? Map.of() : effective.data().args();
    }

    private static void putArgs(Map<String, Object> target, Object value) {
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getKey() != null) target.put(String.valueOf(e.getKey()), e.getValue());
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void deepMerge(Map<String, Object> base, Map<String, Object> overrides) {
        if (overrides == null) return;
        for (Map.Entry<String, Object> e : overrides.entrySet()) {
            Object existing = base.get(e.getKey());
            Object value = e.getValue();
            if (existing instanceof Map<?, ?> existingMap && value instanceof Map<?, ?> valueMap) {
                Map<String, Object> merged = new LinkedHashMap<>();
                for (Map.Entry<?, ?> x : existingMap.entrySet()) {
                    if (x.getKey() != null) merged.put(String.valueOf(x.getKey()), x.getValue());
                }
                for (Map.Entry<?, ?> x : valueMap.entrySet()) {
                    if (x.getKey() != null) merged.put(String.valueOf(x.getKey()), x.getValue());
                }
                base.put(e.getKey(), merged);
            } else {
                base.put(e.getKey(), value);
            }
        }
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : (b == null ? "" : b);
    }
}
