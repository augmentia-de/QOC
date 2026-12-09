package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.PermissionDecision;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.model.tool.ToolCallConfirmationPolicy;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.function.Function;

/**
 * Spring AI Core {@link ToolCallConfirmationPolicy} backed by the QOC
 * permission decision: only an {@code ASK} decision pauses the tool call for a
 * person. A hard {@code DENY} is enforced before execution by
 * {@link PermissionGateFeature}; {@code ALLOW} runs.
 *
 * <p>The decision function receives the model's tool call (name and
 * arguments). The rule inputs stay in the QOC host.</p>
 */
public final class PermissionConfirmationPolicy implements ToolCallConfirmationPolicy {

    private final Function<AssistantMessage.ToolCall, PermissionDecision> decision;

    public PermissionConfirmationPolicy(Function<AssistantMessage.ToolCall, PermissionDecision> decision) {
        if (decision == null) throw new IllegalArgumentException("decision must not be null");
        this.decision = decision;
    }

    @Override
    public boolean requiresConfirmation(AssistantMessage.ToolCall toolCall, @Nullable ToolMetadata toolMetadata) {
        if (toolCall == null) return false;
        return decision.apply(toolCall) instanceof PermissionDecision.Ask;
    }
}
