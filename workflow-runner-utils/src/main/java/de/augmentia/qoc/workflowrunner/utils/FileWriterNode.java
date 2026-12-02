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
import java.nio.file.StandardOpenOption;
import java.util.*;

public final class FileWriterNode implements NodeHandler {
    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String path = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "path", "file_path", "filePath"), "");
        String content = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "content", "data"), input);
        String encoding = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "encoding"), "UTF-8");
        boolean append = Boolean.parseBoolean(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "append"), "false"));
        boolean returnContent = Boolean.parseBoolean(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts,
                "return_content", "returnContent"), "false"));

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            if (path == null || path.isBlank()) {
                throw new IllegalArgumentException("path is required");
            }
            // Relative paths belong to the run workspace, not to the process
            // working directory of the host.
            Path workspace = NodeDispatchHelper.workspace(opts);
            Path candidate = Path.of(path);
            Path filePath = (candidate.isAbsolute() ? candidate : workspace.resolve(candidate)).normalize();
            if (!filePath.startsWith(workspace)) {
                throw new IllegalArgumentException("path escapes workspace: " + path);
            }
            if (filePath.getParent() != null) Files.createDirectories(filePath.getParent());
            if (append) {
                Files.writeString(filePath, content, java.nio.charset.Charset.forName(encoding), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } else {
                Files.writeString(filePath, content, java.nio.charset.Charset.forName(encoding));
            }
            structured.put("status", "SUCCESS");
            structured.put("outcome", "SUCCESS");
            structured.put("path", path);
            structured.put("bytes_written", content.length());
            if (returnContent) structured.put("content", content);
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
            structured.put("path", path);
            ctx.setNodeOutput(node.id(), structured);
            GlobalStatus gs = GlobalStatus.RETRYABLE_FAILURE;
            return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                    NodeResult.Status.FAILED, null, null, TokenCount.zero(), gs, null, "WRITE_FAILED");
        }
        ctx.setNodeOutput(node.id(), structured);
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), GlobalStatus.SUCCESS, null, "");
    }
}