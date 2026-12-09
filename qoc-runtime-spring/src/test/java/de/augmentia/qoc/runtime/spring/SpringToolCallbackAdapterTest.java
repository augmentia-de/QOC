package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class SpringToolCallbackAdapterTest {

    @Test
    void wrapsASpringCallbackAsAQocTool() {
        ToolCallback callback = callback();

        ToolDefinition definition = SpringToolCallbackAdapter.toToolDefinition(callback, ToolOptions.defaults());

        assertThat(definition.name().value()).isEqualTo("echo");
        assertThat(definition.description()).isEqualTo("echoes");
        assertThat(definition.inputSchema()).isInstanceOf(Schema.Obj.class);
        ToolContext context = new ToolContext(SessionId.create(), AgentId.create(),
                MessageId.create(), CallId.create());
        ToolOutcome outcome = definition.execute().execute(
                de.augmentia.oc.engine.core.json.Json.parse("{\"x\":\"hi\"}").valueOrNull(), context);
        assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
        assertThat(((ToolOutcome.Ok) outcome).result().content().getFirst())
                .isEqualTo(new de.augmentia.oc.engine.core.model.ToolContent.TextItem("echo:hi"));
    }

    @Test
    void passesTheQocIdentityToTheSpringContext() {
        AtomicReference<org.springframework.ai.chat.model.ToolContext> seen = new AtomicReference<>();
        ToolCallback callback = new ToolCallback() {
            @Override
            public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
                return org.springframework.ai.tool.definition.ToolDefinition.builder()
                        .name("probe").description("probe").inputSchema("{}").build();
            }

            @Override
            public String call(String toolInput, org.springframework.ai.chat.model.ToolContext toolContext) {
                seen.set(toolContext);
                return "ok";
            }

            @Override
            public String call(String toolInput) {
                return "ok";
            }
        };
        ToolContext context = new ToolContext(SessionId.create(), AgentId.create(),
                MessageId.create(), CallId.create());

        SpringToolCallbackAdapter.toToolDefinition(callback, ToolOptions.defaults())
                .execute().execute(JsonValue.of("{}"), context);

        assertThat(seen.get().getContext())
                .containsEntry(SpringToolCallbackAdapter.KEY_SESSION_ID, context.sessionId().value())
                .containsEntry(SpringToolCallbackAdapter.KEY_CALL_ID, context.callId().value());
    }

    @Test
    void turnsACallbackFailureIntoAToolOutcome() {
        ToolCallback callback = new ToolCallback() {
            @Override
            public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
                return org.springframework.ai.tool.definition.ToolDefinition.builder()
                        .name("boom").description("boom").inputSchema("{}").build();
            }

            @Override
            public String call(String toolInput) {
                throw new IllegalStateException("kaputt");
            }
        };
        ToolContext context = new ToolContext(SessionId.create(), AgentId.create(),
                MessageId.create(), CallId.create());

        ToolOutcome outcome = SpringToolCallbackAdapter.toToolDefinition(callback, ToolOptions.defaults())
                .execute().execute(JsonValue.of("{}"), context);

        assertThat(outcome).isInstanceOf(ToolOutcome.Failed.class);
        assertThat(((ToolOutcome.Failed) outcome).error().message()).contains("kaputt");
    }

    private static ToolCallback callback() {
        return new ToolCallback() {
            @Override
            public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
                return org.springframework.ai.tool.definition.ToolDefinition.builder()
                        .name("echo")
                        .description("echoes")
                        .inputSchema("{\"type\":\"object\",\"properties\":{\"x\":{\"type\":\"string\"}}}")
                        .build();
            }

            @Override
            public String call(String toolInput) {
                return "echo:" + toolInput.replaceAll(".*\"x\":\"([^\"]*)\".*", "$1");
            }
        };
    }
}
