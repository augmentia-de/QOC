package de.augmentia.oc.engine.runtime.tool.validation;

import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.model.ToolContent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Validation hook that runs basic checks after edit/write/patch operations
 * and returns findings as part of the tool result. Follows the "move repeated
 * checks into the build" principle: instead of relying on the agent to remember
 * to run checks, the hook runs them automatically after each file modification.
 *
 * <p>Checks performed:
 * <ul>
 *   <li>File size limit (max 1 MB)</li>
 *   <li>UTF-8 encoding validity</li>
 *   <li>TODO/FIXME detection (warning only)</li>
 * </ul>
 *
 * <p>For deeper checks (Checkstyle, ArchUnit), integrate via the
 * {@link Hooks#afterToolCall} contract by subclassing or composing.
 */
public final class ValidationHook implements Hooks {

    private static final Logger LOG = Logger.getLogger(ValidationHook.class.getName());
    private static final long MAX_FILE_BYTES = 1_024 * 1_024; // 1 MB

    @Override
    public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
        return call; // no pre-check
    }

    @Override
    public ToolResult afterToolCall(ToolContext context, ToolResult result) {
        if (context == null || result == null) return result;
        List<ToolContent> content = new ArrayList<>(result.content());
        List<String> findings = new ArrayList<>();

        // Only validate file-modifying tools
        Object pathObj = result.metadata() == null ? null : result.metadata().get("path");
        if (pathObj == null && result.metadata() != null) {
            // EditTool stores path under "files" list
            Object files = result.metadata().get("files");
            if (files instanceof List<?> fileList && !fileList.isEmpty()
                    && fileList.get(0) instanceof Map<?, ?> fileMap) {
                pathObj = fileMap.get("path");
            }
        }
        if (pathObj instanceof String pathStr && !pathStr.isBlank()) {
            try {
                Path file = Path.of(pathStr);
                if (Files.isRegularFile(file)) {
                    long size = Files.size(file);
                    if (size > MAX_FILE_BYTES) {
                        findings.add("WARNING: file exceeds 1MB (" + size + " bytes): " + pathStr);
                    }
                    // Check UTF-8 encoding
                    try {
                        Files.readString(file, StandardCharsets.UTF_8);
                    } catch (Exception e) {
                        findings.add("ERROR: file is not valid UTF-8: " + pathStr);
                    }
                    // Check for TODO/FIXME (warning only)
                    String text = Files.readString(file, StandardCharsets.UTF_8);
                    if (text.contains("TODO") || text.contains("FIXME")) {
                        findings.add("WARNING: TODO/FIXME found in " + pathStr);
                    }
                }
            } catch (Exception e) {
                LOG.fine("ValidationHook: cannot validate " + pathStr + ": " + e.getMessage());
            }
        }

        if (!findings.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String f : findings) {
                sb.append(f).append("\n");
            }
            content.add(new ToolContent.TextItem(sb.toString().trim()));
            LOG.fine("ValidationHook findings: " + findings);
        }

        return new ToolResult(result.output(), content, result.metadata());
    }
}