package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Guardrail;
import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;

import java.util.List;

/**
 * Adapts a list of named guardrails to the Hooks interface.
 * Applies beforeToolCall and afterToolCall in order.
 */
public final class GuardrailHooksAdapter implements Hooks {

    private final List<Guardrail> guardrails;

    public GuardrailHooksAdapter(List<Guardrail> guardrails) {
        this.guardrails = guardrails == null ? List.of() : List.copyOf(guardrails);
    }

    public GuardrailHooksAdapter(GuardrailRegistry registry, List<String> names) {
        this(registry == null ? List.of() : registry.resolve(names));
    }

    @Override
    public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
        ToolCall current = call;
        for (Guardrail g : guardrails) {
            current = g.beforeToolCall(context, current);
            if (current == null) return null; // blocked
        }
        return current;
    }

    @Override
    public ToolResult afterToolCall(ToolContext context, ToolResult result) {
        ToolResult current = result;
        for (Guardrail g : guardrails) {
            current = g.afterToolCall(context, current);
        }
        return current;
    }
}