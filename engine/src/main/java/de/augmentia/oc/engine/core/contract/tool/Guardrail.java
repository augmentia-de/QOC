package de.augmentia.oc.engine.core.contract.tool;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;

/**
 * A named guardrail that can inspect/modify tool calls and results.
 * Built-in guardrails: pii-redaction, secret-scan, path-guard, prompt-injection-check.
 */
public interface Guardrail {
    /** Unique name of this guardrail. */
    String name();

    /** Inspect/modify the tool call before execution. Return null to block. */
    default ToolCall beforeToolCall(ToolContext context, ToolCall call) {
        return call;
    }

    /** Inspect/modify the tool result after execution. */
    default ToolResult afterToolCall(ToolContext context, ToolResult result) {
        return result;
    }
}