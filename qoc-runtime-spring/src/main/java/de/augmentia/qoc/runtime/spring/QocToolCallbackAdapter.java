package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.json.Json;
import org.springframework.ai.tool.ToolCallback;

/**
 * Presents a QOC tool to a Spring AI chat model as a {@link ToolCallback}
 * definition.
 *
 * <p>The callback is never executed by Spring: QOC owns tool execution after
 * its snapshot, permission, decode and bounding checks (decision D5). Calling
 * it is therefore an error.</p>
 */
public final class QocToolCallbackAdapter implements ToolCallback {

    private final ToolDefinition tool;

    public QocToolCallbackAdapter(ToolDefinition tool) {
        if (tool == null) throw new IllegalArgumentException("tool must not be null");
        this.tool = tool;
    }

    public ToolDefinition qocTool() {
        return tool;
    }

    @Override
    public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
        return org.springframework.ai.tool.definition.ToolDefinition.builder()
                .name(tool.effectiveName())
                .description(tool.description())
                .inputSchema(Json.encode(JsonSchemaWriter.write(tool.inputSchema())))
                .build();
    }

    @Override
    public String call(String toolInput) {
        throw new IllegalStateException(
                "QOC executes tools; " + tool.effectiveName() + " is a model-side definition only");
    }
}
