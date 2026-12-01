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
 * Reads a JSON file from the workspace and exposes its parsed content as the
 * node output (P0.4). Conditions and templates can then reference fields via
 * {@code <nodeId>.output.<field>}.
 */
public final class FileJsonNode implements NodeHandler {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String path = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "path", "file_path", "filePath", "file"), "");
        String encoding = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "encoding"), "UTF-8");

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Path workspace = NodeDispatchHelper.workspace(opts);
            Path filePath = workspace.resolve(path).normalize();
            if (!filePath.startsWith(workspace)) {
                throw new IllegalArgumentException("path escapes workspace: " + path);
            }
            String content = Files.readString(filePath, java.nio.charset.Charset.forName(encoding));
            Object parsed = MAPPER.readValue(content, Object.class);
            structured.put("status", "SUCCESS");
            structured.put("outcome", "SUCCESS");
            structured.put("path", path);
            structured.put("content", parsed);
            if (parsed instanceof Map<?, ?> m) {
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    if (e.getKey() != null) structured.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
            structured.put("path", path);
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = "SUCCESS".equals(structured.get("status")) ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }
}
