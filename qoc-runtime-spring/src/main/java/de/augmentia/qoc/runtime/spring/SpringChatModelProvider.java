package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.provider.GenerationOptions;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.contract.provider.ProviderAdapter;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.model.ToolName;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.util.MimeType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * QOC {@link ProviderAdapter} on a Spring AI {@link ChatModel}.
 *
 * <p>The Spring model owns the provider transport; QOC keeps the step loop,
 * tool execution, permissions and persistence (decision D5). Tool callbacks are
 * passed to the model as definitions only: QOC executes the tools after its
 * own checks.</p>
 *
 * <p>Mapping notes:</p>
 * <ul>
 *   <li>Provider tool-call ids are mapped to fresh QOC {@link CallId}s, as the
 *       QOC OpenAI adapter does; the QOC id is persisted and sent back in the
 *       assistant message and the tool result, so the conversation stays
 *       self-consistent.</li>
 *   <li>Media content is bridged with a modality-based MIME type; the QOC
 *       contract carries no MIME type.</li>
 *   <li>The stream is consumed eagerly to build the QOC event stream; the
 *       text deltas keep their order.</li>
 * </ul>
 */
public final class SpringChatModelProvider implements ProviderAdapter {

    private static final String TEXT_BLOCK = "text-0";
    private static final String REASONING_BLOCK = "reasoning-0";

    private final ChatModel chatModel;

    public SpringChatModelProvider(ChatModel chatModel) {
        if (chatModel == null) throw new IllegalArgumentException("chatModel must not be null");
        this.chatModel = chatModel;
    }

    public ChatModel chatModel() {
        return chatModel;
    }

    @Override
    public Stream<ModelEvent> stream(ModelRequest request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        Prompt prompt = toPrompt(request);
        try {
            return toModelEvents(chatModel.stream(prompt).toStream());
        } catch (RuntimeException e) {
            return Stream.of(SpringFailureClassifier.classify(e));
        }
    }

    // ------------------------------------------------------------------
    // Request: QOC -> Spring
    // ------------------------------------------------------------------

    public Prompt toPrompt(ModelRequest request) {
        List<Message> messages = new ArrayList<>();
        for (String line : request.system()) {
            if (line != null && !line.isBlank()) {
                messages.add(new SystemMessage(line));
            }
        }
        for (ModelMessage message : request.messages()) {
            messages.add(toMessage(message));
        }
        return new Prompt(messages, toOptions(request));
    }

    private Message toMessage(ModelMessage message) {
        return switch (message) {
            case ModelMessage.User user -> userMessage(user);
            case ModelMessage.Assistant assistant -> assistantMessage(assistant);
            case ModelMessage.ToolResult result -> toolResponse(result);
        };
    }

    private UserMessage userMessage(ModelMessage.User user) {
        StringBuilder text = new StringBuilder();
        List<Media> media = new ArrayList<>();
        for (ModelContent content : user.content()) {
            switch (content) {
                case ModelContent.Text t -> appendLine(text, t.text());
                case ModelContent.Media m -> media.add(toMedia(m));
                case ModelContent.ToolCall ignored -> {
                    // A user message never carries tool calls in the QOC contract.
                }
            }
        }
        UserMessage.Builder builder = UserMessage.builder().text(text.toString());
        return media.isEmpty() ? builder.build() : builder.media(media).build();
    }

    private Media toMedia(ModelContent.Media media) {
        String mimeType = switch (media.modality()) {
            case IMAGE -> "image/png";
            case AUDIO -> "audio/mpeg";
            case VIDEO -> "video/mp4";
            case PDF -> "application/pdf";
            case TEXT -> "text/plain";
        };
        return Media.builder()
                .mimeType(MimeType.valueOf(mimeType))
                .data(media.data())
                .build();
    }

    private AssistantMessage assistantMessage(ModelMessage.Assistant assistant) {
        StringBuilder text = new StringBuilder();
        List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
        for (ModelContent content : assistant.content()) {
            switch (content) {
                case ModelContent.Text t -> appendLine(text, t.text());
                case ModelContent.ToolCall call -> toolCalls.add(new AssistantMessage.ToolCall(
                        call.callId().value(), "function", call.name().value(), Json.encode(call.input())));
                case ModelContent.Media ignored -> {
                    // Assistant media is not part of the QOC contract.
                }
            }
        }
        return AssistantMessage.builder()
                .content(text.toString())
                .toolCalls(toolCalls)
                .build();
    }

    private ToolResponseMessage toolResponse(ModelMessage.ToolResult result) {
        return ToolResponseMessage.builder()
                .responses(List.of(new ToolResponseMessage.ToolResponse(
                        result.callId().value(), result.name().value(), outcomeText(result.outcome()))))
                .build();
    }

    private static String outcomeText(OutcomePayload outcome) {
        return switch (outcome) {
            case OutcomePayload.Text t -> t.text();
            case OutcomePayload.Json j -> Json.encode(j.value());
            case OutcomePayload.Content c -> {
                StringBuilder text = new StringBuilder();
                for (ToolContent item : c.items()) {
                    if (item instanceof ToolContent.TextItem t) appendLine(text, t.text());
                }
                yield text.toString();
            }
        };
    }

    private ChatOptions toOptions(ModelRequest request) {
        GenerationOptions generation = request.generation();
        boolean hasTools = !request.tools().isEmpty();
        if (!hasTools) {
            ChatOptions.Builder<?> builder = ChatOptions.builder()
                    .model(request.model().model().value());
            applyGeneration(builder, generation);
            return builder.build();
        }
        ToolCallingChatOptions.Builder<?> builder = ToolCallingChatOptions.builder()
                .model(request.model().model().value())
                .toolCallbacks(request.tools().stream().map(QocToolCallbackAdapter::new).map(ToolCallback.class::cast).toList());
        applyGeneration(builder, generation);
        return builder.build();
    }

    private static void applyGeneration(ChatOptions.Builder<?> builder, GenerationOptions generation) {
        generation.temperature().ifPresent(t -> builder.temperature(t));
        generation.maxOutputTokens().ifPresent(m -> builder.maxTokens(m));
        generation.topP().ifPresent(p -> builder.topP(p));
        if (!generation.stop().isEmpty()) {
            builder.stopSequences(generation.stop());
        }
    }

    // ------------------------------------------------------------------
    // Response: Spring -> QOC
    // ------------------------------------------------------------------

    static Stream<ModelEvent> toModelEvents(Stream<ChatResponse> responses) {
        List<ModelEvent> events = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        boolean textStarted = false;
        boolean reasoningStarted = false;
        Set<String> seenToolCalls = new LinkedHashSet<>();
        Map<String, CallId> callIds = new LinkedHashMap<>();
        List<ChatModelFrame.Content> frames = new ArrayList<>();
        ChatResponse aggregated = null;
        boolean failed = false;
        try {
            // spring-ai-agent normalizes the chunk stream into typed frames
            // (text/reasoning deltas, complete tool calls) and aggregates the
            // final response.
            aggregated = org.springframework.ai.chat.model.frame.ChatModelFrames.consume(
                    org.springframework.ai.chat.model.frame.ChatModelFrames.from(
                            reactor.core.publisher.Flux.fromStream(responses)),
                    frames::add);
        } catch (RuntimeException e) {
            failed = true;
            events.add(SpringFailureClassifier.classify(e));
        }
        if (!failed) {
            for (ChatModelFrame.Content frame : frames) {
                switch (frame) {
                    case ChatModelFrame.TextDelta delta -> {
                        if (!textStarted) {
                            textStarted = true;
                            events.add(new ModelEvent.TextStarted(TEXT_BLOCK));
                        }
                        text.append(delta.text());
                        events.add(new ModelEvent.TextDelta(TEXT_BLOCK, delta.text()));
                    }
                    case ChatModelFrame.TextComplete ignored -> {
                    }
                    case ChatModelFrame.ReasoningDelta delta -> {
                        String value = delta.text() != null ? delta.text() : delta.summary();
                        if (value == null || value.isEmpty()) continue;
                        if (!reasoningStarted) {
                            reasoningStarted = true;
                            events.add(new ModelEvent.ReasoningStarted(REASONING_BLOCK));
                        }
                        reasoning.append(value);
                        events.add(new ModelEvent.ReasoningDelta(REASONING_BLOCK, value));
                    }
                    case ChatModelFrame.ReasoningComplete ignored -> {
                    }
                    case ChatModelFrame.ToolCallComplete complete -> {
                        AssistantMessage.ToolCall call = complete.toolCall();
                        if (!seenToolCalls.add(call.id())) continue;
                        CallId callId = callIds.computeIfAbsent(call.id(), ignored -> CallId.create());
                        ToolName name = new ToolName(call.name());
                        events.add(new ModelEvent.ToolInputStarted(callId, name));
                        events.add(new ModelEvent.ToolInputEnded(callId, call.arguments()));
                        events.add(new ModelEvent.ToolCallRequested(callId, name, parseArguments(call.arguments())));
                    }
                }
            }
            if (reasoningStarted) {
                events.add(new ModelEvent.ReasoningEnded(REASONING_BLOCK, reasoning.toString()));
            }
            if (textStarted) {
                events.add(new ModelEvent.TextEnded(TEXT_BLOCK, text.toString()));
            }
            FinishReason finish = aggregated == null ? FinishReason.UNKNOWN : finishReason(aggregated.getResult());
            TokenCount usage = aggregated == null ? TokenCount.zero() : usage(aggregated);
            events.add(new ModelEvent.Finished(finish, usage, JsonValue.ofNull()));
        }
        return events.stream();
    }

    private static TokenCount usage(ChatResponse response) {
        Usage responseUsage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        if (responseUsage == null) return TokenCount.zero();
        int input = responseUsage.getPromptTokens() == null ? 0 : responseUsage.getPromptTokens();
        int output = responseUsage.getCompletionTokens() == null ? 0 : responseUsage.getCompletionTokens();
        return TokenCount.of(input, output);
    }

    private static FinishReason finishReason(Generation generation) {
        if (generation.getMetadata() == null || generation.getMetadata().getFinishReasonCategory() == null) {
            return FinishReason.UNKNOWN;
        }
        return switch (generation.getMetadata().getFinishReasonCategory()) {
            case COMPLETED, TOOL_CALL -> FinishReason.NORMAL;
            case TRUNCATED -> FinishReason.LENGTH_LIMIT;
            case FILTERED -> FinishReason.CONTENT_FILTER;
            case OTHER, UNSPECIFIED -> FinishReason.UNKNOWN;
        };
    }

    private static JsonValue parseArguments(String arguments) {
        if (arguments == null || arguments.isBlank()) return JsonValue.ofNull();
        Result<JsonValue> parsed = Json.parse(arguments);
        return parsed.isOk() ? parsed.valueOrNull() : JsonValue.of(arguments);
    }

    private static void appendLine(StringBuilder target, String line) {
        if (line == null || line.isEmpty()) return;
        if (target.length() > 0) target.append('\n');
        target.append(line);
    }

    /** Exposes the tool definition conversion for callers that only need the callbacks. */
    public static List<ToolCallback> toolCallbacks(List<ToolDefinition> tools) {
        return tools.stream().map(QocToolCallbackAdapter::new).map(ToolCallback.class::cast).toList();
    }
}
