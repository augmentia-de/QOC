package de.augmentia.oc.engine.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;

import java.util.List;

/**
 * Combines multiple {@link Hooks} instances into one. beforeToolCall runs all
 * in order; afterToolCall runs all in order; exceptions in after-hooks are
 * swallowed per-hook (fail-open).
 */
public class CompositeHooks implements Hooks {
    private final List<Hooks> delegates;

    public CompositeHooks(Hooks... delegates) {
        this.delegates = java.util.Arrays.stream(delegates)
                .filter(d -> d != null)
                .toList();
    }



    @Override
    public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
        ToolCall current = call;
        for (Hooks h : delegates) {
            current = h.beforeToolCall(context, current);
            if (current == null) return null;
        }
        return current;
    }

    @Override
    public ToolResult afterToolCall(ToolContext context, ToolResult result) {
        ToolResult current = result;
        for (Hooks h : delegates) {
            try {
                current = h.afterToolCall(context, current);
            } catch (RuntimeException ignored) {
            }
            if (current == null) return result;
        }
        return current;
    }
}
