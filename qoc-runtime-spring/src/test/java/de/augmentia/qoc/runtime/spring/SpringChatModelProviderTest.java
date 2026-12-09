package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.provider.GenerationOptions;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.ToolName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpringChatModelProviderTest {

    @Test
    void convertsTheQocRequestToSpringMessagesAndOptions() {
        CallId callId = CallId.create();
        ModelRequest request = request(List.of(
                new ModelMessage.User(List.of(new ModelContent.Text("hello")))),
                List.of(tool()));

        Prompt prompt = new SpringChatModelProvider(new ScriptedChatModel(List.of())).toPrompt(request);

        List<Message> messages = prompt.getInstructions();
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(0).getText()).isEqualTo("you are qoc");
        assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(1).getText()).isEqualTo("hello");
        assertThat(prompt.getOptions()).isInstanceOf(org.springframework.ai.model.tool.ToolCallingChatOptions.class);
        var options = (org.springframework.ai.model.tool.ToolCallingChatOptions) prompt.getOptions();
        assertThat(options.getToolCallbacks()).hasSize(1);
        assertThat(options.getToolCallbacks().getFirst().getToolDefinition().name()).isEqualTo("shell");
        assertThat(options.getTemperature()).isEqualTo(0.2);
        assertThat(options.getMaxTokens()).isEqualTo(256);
    }

    @Test
    void convertsAssistantToolCallsAndToolResults() {
        CallId callId = CallId.create();
        ModelMessage assistant = new ModelMessage.Assistant(List.of(
                new ModelContent.Text("calling"),
                new ModelContent.ToolCall(callId, new ToolName("shell"), JsonValue.of("{}"))));
        ModelMessage result = new ModelMessage.ToolResult(callId, new ToolName("shell"),
                new OutcomePayload.Text("ok"));

        Prompt prompt = new SpringChatModelProvider(new ScriptedChatModel(List.of()))
                .toPrompt(request(List.of(assistant, result), List.of()));

        List<Message> messages = prompt.getInstructions();
        AssistantMessage assistantMessage = (AssistantMessage) messages.get(1);
        assertThat(assistantMessage.getText()).isEqualTo("calling");
        assertThat(assistantMessage.getToolCalls()).hasSize(1);
        assertThat(assistantMessage.getToolCalls().getFirst().id()).isEqualTo(callId.value());
        ToolResponseMessage toolResponse = (ToolResponseMessage) messages.get(2);
        assertThat(toolResponse.getResponses()).hasSize(1);
        assertThat(toolResponse.getResponses().getFirst().id()).isEqualTo(callId.value());
        assertThat(toolResponse.getResponses().getFirst().responseData()).isEqualTo("ok");
    }

    @Test
    void mapsStreamedTextToolCallsAndUsage() {
        AssistantMessage first = AssistantMessage.builder().content("Hel").build();
        AssistantMessage.ToolCall toolCall = new AssistantMessage.ToolCall(
                "provider-call-1", "function", "shell", "{\"command\":\"ls\"}");
        AssistantMessage second = AssistantMessage.builder().content("lo").toolCalls(List.of(toolCall)).build();
        List<ChatResponse> responses = List.of(
                response(first, "stop", new org.springframework.ai.chat.metadata.DefaultUsage(10, 2)),
                response(second, "tool_calls", new org.springframework.ai.chat.metadata.DefaultUsage(12, 5)));

        List<ModelEvent> events = SpringChatModelProvider.toModelEvents(responses.stream()).toList();

        assertThat(events.subList(0, 4)).containsExactly(
                new ModelEvent.TextStarted("text-0"),
                new ModelEvent.TextDelta("text-0", "Hel"),
                new ModelEvent.TextDelta("text-0", "lo"),
                new ModelEvent.ToolInputStarted(events.stream()
                        .filter(ModelEvent.ToolInputStarted.class::isInstance)
                        .map(ModelEvent.ToolInputStarted.class::cast).findFirst().orElseThrow().callId(),
                        new ToolName("shell")));
        ModelEvent.ToolCallRequested requested = events.stream()
                .filter(ModelEvent.ToolCallRequested.class::isInstance)
                .map(ModelEvent.ToolCallRequested.class::cast).findFirst().orElseThrow();
        assertThat(requested.name()).isEqualTo(new ToolName("shell"));
        assertThat(requested.input()).isEqualTo(Json.parse("{\"command\":\"ls\"}").valueOrNull());
        assertThat(events.get(events.size() - 2)).isEqualTo(new ModelEvent.TextEnded("text-0", "Hello"));
        ModelEvent.Finished finished = (ModelEvent.Finished) events.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.NORMAL);
        assertThat(finished.usage()).isEqualTo(TokenCount.of(12, 5));
    }

    @Test
    void theToolCallbackIsADefinitionOnly() {
        QocToolCallbackAdapter callback = new QocToolCallbackAdapter(tool());
        assertThat(callback.getToolDefinition().name()).isEqualTo("shell");
        assertThat(callback.getToolDefinition().inputSchema()).contains("\"type\"");
        assertThatThrownBy(() -> callback.call("{}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("QOC executes tools");
    }

    private static ChatResponse response(AssistantMessage message, String finishReason, Usage usage) {
        Generation generation = new Generation(message,
                ChatGenerationMetadata.builder().finishReason(finishReason).build());
        return new ChatResponse(List.of(generation),
                ChatResponseMetadata.builder().usage(usage).build());
    }

    private static ModelRequest request(List<ModelMessage> messages, List<ToolDefinition> tools) {
        return new ModelRequest(
                ModelRef.of(ProviderId.create(), ModelId.create()),
                List.of("you are qoc"), messages, tools, Option.none(),
                new GenerationOptions(Option.some(0.2), Option.some(256), Option.none(), List.of()),
                Map.of(), Map.of(), Option.none());
    }

    private static ToolDefinition tool() {
        return new ToolDefinition(new ToolName("shell"), "run a command",
                Schema.obj(Map.of("command", Schema.str())), Option.none(),
                (input, context) -> new de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Ok(
                        ToolResult.of("ok")),
                ToolOptions.defaults());
    }

    /** Chat model that replays scripted responses. */
    static final class ScriptedChatModel implements ChatModel {

        private final List<ChatResponse> responses;

        ScriptedChatModel(List<ChatResponse> responses) {
            this.responses = List.copyOf(responses);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return responses.getLast();
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.fromIterable(responses);
        }

        @Override
        public ChatOptions getOptions() {
            return ChatOptions.builder().build();
        }
    }
}
