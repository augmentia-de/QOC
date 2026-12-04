package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Guardrail;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.ToolName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GuardrailHooksAdapterTest {

    private final ToolContext context = new ToolContext(SessionId.create(), AgentId.create(),
            MessageId.create(), CallId.create());

    @Test
    void appliesGuardrailsInOrderUntilBlocked() {
        Guardrail allow = new Guardrail() {
            @Override public String name() { return "allow"; }
            @Override public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
                return new ToolCall(call.id(), call.name(), JsonValue.of("allowed"));
            }
        };
        Guardrail block = new Guardrail() {
            @Override public String name() { return "block"; }
            @Override public ToolCall beforeToolCall(ToolContext context, ToolCall call) { return null; }
        };
        GuardrailHooksAdapter adapter = new GuardrailHooksAdapter(List.of(allow, block));

        ToolCall result = adapter.beforeToolCall(context,
                new ToolCall(CallId.create(), new ToolName("echo"), JsonValue.ofNull()));

        assertThat(result).isNull();
    }

    @Test
    void afterToolCallPassesThroughGuardrails() {
        Guardrail identity = new Guardrail() {
            @Override public String name() { return "identity"; }
        };
        ToolResult input = ToolResult.of("ok");
        ToolResult result = new GuardrailHooksAdapter(List.of(identity)).afterToolCall(context, input);

        assertThat(result).isSameAs(input);
    }
}
