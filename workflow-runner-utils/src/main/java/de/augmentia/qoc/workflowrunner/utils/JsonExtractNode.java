package de.augmentia.qoc.workflowrunner.utils;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Generic JSON extractor (P0.4): reads JSON from a file or inline data and
 * extracts a (dotted) path into the node output and optionally into workflow state.
 */
public final class JsonExtractNode implements NodeHandler {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Object MISSING = new Object();

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String file = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "file", "path", "filePath"), "");
        String data = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "data", "json", "input"), "");
        String jsonPath = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "jsonPath", "path_expr", "extract"), "");
        String outputKey = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "outputKey", "output_key"), "value");
        String stateKey = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "stateKey", "state_key"), "");

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object root;
            if (!file.isBlank()) {
                Path workspace = NodeDispatchHelper.workspace(opts);
                Path fp = workspace.resolve(file).normalize();
                if (!fp.startsWith(workspace)) throw new IllegalArgumentException("path escapes workspace: " + file);
                String content = Files.readString(fp);
                root = MAPPER.readValue(content, Object.class);
            } else if (!data.isBlank()) {
                root = MAPPER.readValue(data, Object.class);
            } else {
                throw new IllegalArgumentException("either 'file' or 'data' is required");
            }

            Object value = extract(root, jsonPath);
            if (value == MISSING) throw new IllegalArgumentException("path not found: " + jsonPath);

            structured.put("status", "SUCCESS");
            structured.put("outcome", "SUCCESS");
            structured.put(outputKey, value);
            structured.put("value", value);
            structured.put("path", jsonPath);

            if (!stateKey.isBlank()) {
                ctx.setState(stateKey, value);
            }
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = "SUCCESS".equals(structured.get("status")) ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }

    /** Simple dotted-path extractor (supports maps and list indices). */
    static Object extract(Object root, String path) {
        if (path == null || path.isBlank()) return root;
        Object cur = root;
        for (String seg : path.split("\\.")) {
            if (seg.isBlank()) continue;
            if (cur instanceof Map<?, ?> m) {
                if (!m.containsKey(seg)) return MISSING;
                cur = m.get(seg);
            } else if (cur instanceof java.util.List<?> l) {
                int idx;
                try { idx = Integer.parseInt(seg); } catch (NumberFormatException e) { return MISSING; }
                if (idx < 0 || idx >= l.size()) return MISSING;
                cur = l.get(idx);
            } else {
                return MISSING;
            }
        }
        return cur;
    }

    /** Sentinel for missing path. */
}
