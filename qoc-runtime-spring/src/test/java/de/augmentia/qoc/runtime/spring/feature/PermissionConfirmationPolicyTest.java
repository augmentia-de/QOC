package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.PermissionDecision;
import de.augmentia.oc.engine.core.model.Option;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.model.tool.ToolCallConfirmationPolicy;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionConfirmationPolicyTest {

    private final AssistantMessage.ToolCall call =
            new AssistantMessage.ToolCall("call-1", "function", "shell", "{\"command\":\"ls\"}");

    @Test
    void onlyAnAskDecisionRequiresConfirmation() {
        assertThat(policy(new PermissionDecision.Ask(Option.none())).requiresConfirmation(call, null)).isTrue();
        assertThat(policy(new PermissionDecision.Allowed(Option.none())).requiresConfirmation(call, null)).isFalse();
        assertThat(policy(new PermissionDecision.Denied("no", List.of())).requiresConfirmation(call, null)).isFalse();
    }

    @Test
    void theDecisionSeesTheToolCall() {
        ToolCallConfirmationPolicy policy = new PermissionConfirmationPolicy(
                toolCall -> "shell".equals(toolCall.name())
                        ? new PermissionDecision.Ask(Option.some("confirm shell"))
                        : new PermissionDecision.Allowed(Option.none()));
        assertThat(policy.requiresConfirmation(call, null)).isTrue();
        assertThat(policy.requiresConfirmation(
                new AssistantMessage.ToolCall("call-2", "function", "read", "{}"), null)).isFalse();
    }

    private static ToolCallConfirmationPolicy policy(PermissionDecision decision) {
        return new PermissionConfirmationPolicy(toolCall -> decision);
    }
}
