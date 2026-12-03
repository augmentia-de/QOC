package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class FileReaderNode implements NodeHandler {
    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String path = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "path", "file_path", "filePath"), "");
        String encoding = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "encoding"), "UTF-8");

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            if (path == null || path.isBlank()) {
                throw new IllegalArgumentException("path is required");
            }
            Path workspace = NodeDispatchHelper.workspace(opts);
            Path candidate = Path.of(path);
            Path filePath = candidate.isAbsolute()
                    ? candidate.normalize()
                    : workspace.resolve(candidate).normalize();
            if (!filePath.startsWith(workspace)) {
                throw new IllegalArgumentException("path escapes workspace: " + path);
            }
            String content = Files.readString(filePath, java.nio.charset.Charset.forName(encoding));
            structured.put("status", "SUCCESS");
            structured.put("outcome", "SUCCESS");
            structured.put("content", content);
            structured.put("file_size", content.length());
            structured.put("path", path);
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