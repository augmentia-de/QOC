package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonSchema;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.ToolName;
import org.springframework.ai.tool.ToolCallback;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Wraps a Spring AI {@link ToolCallback} as a QOC tool so the QOC runtime can
 * invoke it after its own checks.
 */
public final class SpringToolCallbackAdapter {

    /** Context keys passed to the Spring callback. */
    public static final String KEY_SESSION_ID = "qoc.sessionId";
    public static final String KEY_AGENT_ID = "qoc.agentId";
    public static final String KEY_MESSAGE_ID = "qoc.messageId";
    public static final String KEY_CALL_ID = "qoc.callId";

    private SpringToolCallbackAdapter() {
    }

    /**
     * The QOC tool definition for a Spring callback. The input schema is
     * parsed from the callback's JSON schema; an unparseable schema becomes
     * {@link Schema#any()}.
     */
    public static ToolDefinition toToolDefinition(ToolCallback callback, ToolOptions options) {
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        var definition = callback.getToolDefinition();
        Schema schema = parseSchema(definition.inputSchema());
        return new ToolDefinition(
                new ToolName(definition.name()),
                definition.description(),
                schema,
                Option.none(),
                (input, context) -> execute(callback, input, context),
                options);
    }

    private static Schema parseSchema(String inputSchema) {
        if (inputSchema == null || inputSchema.isBlank()) return Schema.any();
        var parsed = Json.parse(inputSchema);
        if (!parsed.isOk()) return Schema.any();
        var schema = JsonSchema.parse(parsed.valueOrNull());
        return schema.isOk() ? schema.valueOrNull() : Schema.any();
    }

    private static ToolOutcome execute(ToolCallback callback, JsonValue input, ToolContext context) {
        try {
            String result = callback.call(Json.encode(input), toSpringContext(context));
            return new ToolOutcome.Ok(ToolResult.of(result == null ? "" : result));
        } catch (RuntimeException e) {
            return new ToolOutcome.Failed(new SessionError.ToolExecutionError(
                    "spring-tool", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private static org.springframework.ai.chat.model.ToolContext toSpringContext(ToolContext context) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(KEY_SESSION_ID, context.sessionId().value());
        values.put(KEY_AGENT_ID, context.agentId().value());
        values.put(KEY_MESSAGE_ID, context.messageId().value());
        values.put(KEY_CALL_ID, context.callId().value());
        return new org.springframework.ai.chat.model.ToolContext(values);
    }
}
