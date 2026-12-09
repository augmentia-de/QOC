package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.contract.provider.Choice;
import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.contract.provider.ProviderAdapter;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.ToolName;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.AudioContent;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.PdfFileContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.data.message.VideoContent;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.DefaultChatRequestParameters;
import dev.langchain4j.model.chat.request.ToolChoice;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.CompleteToolCall;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.PartialToolCall;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import dev.langchain4j.model.output.TokenUsage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * LangChain4j implementation of {@link ProviderAdapter}.
 *
 * <p>All LangChain4j types stay inside this class and its package: the engine
 * only sees QOC contracts. The adapter translates requests, maps streaming
 * callbacks to {@link ModelEvent}s and classifies errors into the closed
 * {@link FailureKind} taxonomy.</p>
 *
 * <p>Concurrency: no {@code ThreadLocal} state. Each call gets its own handler
 * and event stream; the only shared state is the bounded tool-call id mapping,
 * which must survive across requests because a tool result re-sends the
 * original provider id.</p>
 */
public final class LangChain4jProviderAdapter implements ProviderAdapter {

    private static final String TEXT_BLOCK = "block-1";
    private static final String REASONING_BLOCK = "reasoning-1";
    private static final int DEFAULT_RESPONSE_MAX = 800;

    private final StreamingChatModel streaming;
    private final ChatModel chat;
    private final StreamingChatModel internalStreaming;
    private final Map<String, String> staticHeaders;
    private final ToolCallIdMapping toolCallIds;
    private final int responseMax;
    private final de.augmentia.oc.engine.core.contract.provider.LlmTrace trace;

    public LangChain4jProviderAdapter() {
        this(null, null, Map.of());
    }

    public LangChain4jProviderAdapter(StreamingChatModel streaming) {
        this(streaming, null, Map.of());
    }

    public LangChain4jProviderAdapter(ChatModel chat) {
        this(null, chat, Map.of());
    }

    public LangChain4jProviderAdapter(StreamingChatModel streaming, ChatModel chat) {
        this(streaming, chat, Map.of());
    }

    public LangChain4jProviderAdapter(StreamingChatModel streaming, ChatModel chat,
                                     Map<String, String> staticHeaders) {
        this(streaming, chat, staticHeaders, new ToolCallIdMapping(), DEFAULT_RESPONSE_MAX,
                de.augmentia.oc.engine.core.contract.provider.LlmTrace.noop());
    }

    public LangChain4jProviderAdapter(StreamingChatModel streaming, ChatModel chat,
                                      Map<String, String> staticHeaders,
                                      de.augmentia.oc.engine.core.contract.provider.LlmTrace trace) {
        this(streaming, chat, staticHeaders, new ToolCallIdMapping(), DEFAULT_RESPONSE_MAX, trace);
    }

    LangChain4jProviderAdapter(StreamingChatModel streaming, ChatModel chat,
                               Map<String, String> staticHeaders, ToolCallIdMapping toolCallIds,
                               int responseMax,
                               de.augmentia.oc.engine.core.contract.provider.LlmTrace trace) {
        this.streaming = streaming;
        this.chat = chat;
        this.staticHeaders = staticHeaders == null ? Map.of() : Map.copyOf(staticHeaders);
        this.toolCallIds = toolCallIds == null ? new ToolCallIdMapping() : toolCallIds;
        this.responseMax = responseMax <= 0 ? DEFAULT_RESPONSE_MAX : responseMax;
        this.trace = trace == null
                ? de.augmentia.oc.engine.core.contract.provider.LlmTrace.noop() : trace;
        this.internalStreaming = streaming == null && chat == null ? defaultStreamingModel(this.staticHeaders) : null;
    }

    private static StreamingChatModel defaultStreamingModel(Map<String, String> headers) {
        String baseUrl = System.getenv().getOrDefault("OPENAI_BASE_URL",
                System.getProperty("OPENAI_BASE_URL", "https://api.openai.com/v1"));
        String apiKey = System.getenv().getOrDefault("OPENAI_API_KEY",
                System.getProperty("OPENAI_API_KEY", "demo-key"));
        return OpenAiStreamingChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .customHeaders(() -> headers)
                .logRequests(false)
                .logResponses(false)
                .timeout(Duration.ofMinutes(2))
                .build();
    }

    @Override
    public Stream<ModelEvent> stream(ModelRequest request) {
        return stream(request, null, 0, null);
    }

    @Override
    public Stream<ModelEvent> stream(ModelRequest request, Consumer<ModelEvent> sink, int callIndex,
                                     AtomicReference<String> summary) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        ChatRequest lcRequest;
        try {
            lcRequest = toChatRequest(request);
        } catch (RuntimeException mappingError) {
            return Stream.of(failure(mappingError));
        }

        if (sink != null) {
            sink.accept(new ModelEvent.LlmRequest("langchain4j", describeRequest(lcRequest, callIndex)));
        }
        trace(() -> trace.request("langchain4j", describeRequest(lcRequest, callIndex)));

        EventStream events = new EventStream();
        StreamingChatResponseHandler handler = handler(events);
        StreamingChatModel model = streaming != null ? streaming : internalStreaming;
        try {
            if (model != null) {
                model.chat(lcRequest, handler);
            } else if (chat != null) {
                handler.onCompleteResponse(chat.chat(lcRequest));
            } else {
                handler.onError(new IllegalStateException("no chat model configured"));
            }
        } catch (Throwable callError) {
            handler.onError(callError);
        }
        return events.stream().peek(event -> appendSummary(summary, event));
    }

    // ------------------------------------------------------------------ request

    private ChatRequest toChatRequest(ModelRequest request) {
        List<ChatMessage> messages = new ArrayList<>();
        for (String system : request.system()) {
            if (system != null && !system.isBlank()) {
                messages.add(SystemMessage.from(system));
            }
        }
        for (ModelMessage message : request.messages()) {
            switch (message) {
                case ModelMessage.User user -> messages.add(toUserMessage(user));
                case ModelMessage.Assistant assistant -> messages.add(toAiMessage(assistant));
                case ModelMessage.ToolResult result -> messages.add(toToolResultMessage(result));
            }
        }

        ChatRequestParameters own = buildParameters(request);
        ChatRequestParameters effective = own;
        StreamingChatModel model = streaming != null ? streaming : internalStreaming;
        if (model != null) {
            ChatRequestParameters defaults = model.defaultRequestParameters();
            if (defaults != null) {
                effective = defaults.overrideWith(own);
            }
        } else if (chat != null) {
            ChatRequestParameters defaults = chat.defaultRequestParameters();
            if (defaults != null) {
                effective = defaults.overrideWith(own);
            }
        }
        if (!request.providerOptions().isEmpty()) {
            effective = withProviderOptions(effective, request.providerOptions());
        }

        return ChatRequest.builder()
                .messages(messages)
                .parameters(effective)
                .build();
    }

    private UserMessage toUserMessage(ModelMessage.User user) {
        List<dev.langchain4j.data.message.Content> contents = new ArrayList<>();
        for (ModelContent content : user.content()) {
            switch (content) {
                case ModelContent.Text text -> {
                    if (!text.text().isEmpty()) contents.add(TextContent.from(text.text()));
                }
                case ModelContent.Media media -> contents.add(toLcContent(media));
                case ModelContent.ToolCall ignored -> {
                    // Tool calls are assistant content; ignore defensively.
                }
            }
        }
        return UserMessage.from(contents);
    }

    private dev.langchain4j.data.message.Content toLcContent(ModelContent.Media media) {
        String base64 = Base64.getEncoder().encodeToString(media.data());
        String name = media.name().orElse("");
        String mime = name.contains("/") ? name : "";
        return switch (media.modality()) {
            case IMAGE -> ImageContent.from(base64, mime.isEmpty() ? "image/png" : mime);
            case AUDIO -> AudioContent.from(base64, mime.isEmpty() ? "audio/wav" : mime);
            case PDF -> PdfFileContent.from(base64, mime.isEmpty() ? "application/pdf" : mime);
            case VIDEO -> VideoContent.from(base64, mime.isEmpty() ? "video/mp4" : mime);
            case TEXT -> TextContent.from(new String(media.data(), java.nio.charset.StandardCharsets.UTF_8));
        };
    }

    private AiMessage toAiMessage(ModelMessage.Assistant assistant) {
        StringBuilder text = new StringBuilder();
        List<ToolExecutionRequest> toolCalls = new ArrayList<>();
        for (ModelContent content : assistant.content()) {
            switch (content) {
                case ModelContent.Text t -> {
                    if (text.length() > 0) text.append('\n');
                    text.append(t.text());
                }
                case ModelContent.ToolCall call -> toolCalls.add(ToolExecutionRequest.builder()
                        .id(toolCallIds.original(call.callId()))
                        .name(call.name().value())
                        .arguments(Json.encode(call.input()))
                        .build());
                case ModelContent.Media ignored -> {
                    // Assistant media is not re-sent as text.
                }
            }
        }
        return AiMessage.from(text.toString(), toolCalls);
    }

    private ToolExecutionResultMessage toToolResultMessage(ModelMessage.ToolResult result) {
        String content = outcomeText(result.outcome());
        ToolExecutionResultMessage message = ToolExecutionResultMessage.from(
                toolCallIds.original(result.callId()), result.name().value(), content);
        Option<Map<String, Object>> metadata = metadataOf(result.outcome());
        if (metadata.isPresent()) {
            Object error = metadata.orElse(Map.of()).get("isError");
            if (Boolean.TRUE.equals(error) || Boolean.TRUE.equals(metadata.orElse(Map.of()).get("error"))) {
                message = message.toBuilder().isError(true).build();
            }
        }
        return message;
    }

    private static Option<Map<String, Object>> metadataOf(OutcomePayload outcome) {
        if (outcome instanceof OutcomePayload.Content content) return content.metadata();
        return Option.none();
    }

    private ChatRequestParameters buildParameters(ModelRequest request) {
        DefaultChatRequestParameters.Builder<?> builder = DefaultChatRequestParameters.builder();
        String modelName = configuredModelName(request);
        if (modelName != null && !modelName.isBlank()) builder.modelName(modelName);
        request.generation().temperature().ifPresent(builder::temperature);
        request.generation().topP().ifPresent(builder::topP);
        request.generation().maxOutputTokens().ifPresent(builder::maxOutputTokens);
        if (!request.generation().stop().isEmpty()) {
            builder.stopSequences(request.generation().stop());
        }
        if (!request.tools().isEmpty()) {
            builder.toolSpecifications(request.tools().stream()
                    .map(this::toToolSpecification)
                    .toList());
        }
        switch (request.toolChoice()) {
            case Option.None<?> ignored -> builder.toolChoice(ToolChoice.AUTO);
            case Option.Some<?> some -> {
                if (some.value() instanceof Choice.None) builder.toolChoice(ToolChoice.NONE);
                else if (some.value() instanceof Choice.Required) builder.toolChoice(ToolChoice.REQUIRED);
                else if (some.value() instanceof Choice.One) builder.toolChoice(ToolChoice.REQUIRED);
                else builder.toolChoice(ToolChoice.AUTO);
            }
        }
        ChatRequestParameters parameters = builder.build();
        return parameters;
    }

    /**
     * Provider options are passed through OpenAI-compatible models as custom
     * request parameters; other providers have no public hook in LC 1.19.3, so
     * the options are ignored there (documented, never silently mis-sent).
     */
    private static ChatRequestParameters withProviderOptions(ChatRequestParameters parameters,
                                                             Map<String, Object> providerOptions) {
        Map<String, Object> custom = new LinkedHashMap<>();
        providerOptions.forEach((key, value) -> custom.put(key, toJavaValue(value)));
        OpenAiChatRequestParameters.Builder builder = OpenAiChatRequestParameters.builder();
        builder.overrideWith(parameters);
        builder.customParameters(custom);
        return builder.build();
    }

    private String configuredModelName(ModelRequest request) {
        StreamingChatModel model = streaming != null ? streaming : internalStreaming;
        ChatRequestParameters defaults = model != null ? model.defaultRequestParameters()
                : (chat != null ? chat.defaultRequestParameters() : null);
        if (defaults != null && defaults.modelName() != null && !defaults.modelName().isBlank()) {
            return defaults.modelName();
        }
        String configured = System.getenv().getOrDefault("ENGINE_MODEL_ID",
                System.getenv().getOrDefault("OPENAI_MODEL", "gpt-4o-mini"));
        return configured == null || configured.isBlank() ? "gpt-4o-mini" : configured;
    }

    // ------------------------------------------------------------------ handler

    private StreamingChatResponseHandler handler(EventStream events) {
        return new StreamingChatResponseHandler() {
            private final StringBuilder text = new StringBuilder();
            private final StringBuilder reasoning = new StringBuilder();
            private final Map<String, CallId> streamCallIds = new HashMap<>();
            private final Set<String> startedToolInputs = new HashSet<>();
            private final Set<String> completedToolCalls = new HashSet<>();
            private boolean textStarted;
            private boolean reasoningStarted;

            @Override
            public void onPartialResponse(String token) {
                if (token == null || token.isEmpty()) return;
                if (!textStarted) {
                    events.emit(new ModelEvent.TextStarted(TEXT_BLOCK));
                    textStarted = true;
                }
                text.append(token);
                events.emit(new ModelEvent.TextDelta(TEXT_BLOCK, token));
            }

            @Override
            public void onPartialThinking(PartialThinking partialThinking) {
                if (partialThinking == null || partialThinking.text() == null
                        || partialThinking.text().isEmpty()) return;
                if (!reasoningStarted) {
                    events.emit(new ModelEvent.ReasoningStarted(REASONING_BLOCK));
                    reasoningStarted = true;
                }
                reasoning.append(partialThinking.text());
                events.emit(new ModelEvent.ReasoningDelta(REASONING_BLOCK, partialThinking.text()));
            }

            @Override
            public void onPartialToolCall(PartialToolCall partial) {
                if (partial == null || partial.id() == null) return;
                CallId callId = callId(partial.id());
                ToolName name = new ToolName(partial.name() == null ? "unknown" : partial.name());
                if (startedToolInputs.add(partial.id())) {
                    events.emit(new ModelEvent.ToolInputStarted(callId, name));
                }
                if (partial.partialArguments() != null && !partial.partialArguments().isEmpty()) {
                    events.emit(new ModelEvent.ToolInputDelta(callId, partial.partialArguments()));
                }
            }

            @Override
            public void onCompleteToolCall(CompleteToolCall completeToolCall) {
                if (completeToolCall == null || completeToolCall.toolExecutionRequest() == null) return;
                emitToolCall(completeToolCall.toolExecutionRequest());
            }

            private void emitToolCall(ToolExecutionRequest request) {
                String providerId = request.id();
                CallId callId = callId(providerId);
                ToolName name = new ToolName(request.name());
                String args = request.arguments() == null ? "" : request.arguments();
                if (startedToolInputs.add(providerId == null ? "" : providerId)) {
                    events.emit(new ModelEvent.ToolInputStarted(callId, name));
                }
                events.emit(new ModelEvent.ToolInputEnded(callId, args));
                events.emit(new ModelEvent.ToolCallRequested(callId, name, parseJson(args)));
                completedToolCalls.add(providerId == null ? "" : providerId);
            }

            private CallId callId(String providerId) {
                String key = providerId == null ? "" : providerId;
                return streamCallIds.computeIfAbsent(key, ignored -> toolCallIds.register(key));
            }

            @Override
            public void onCompleteResponse(ChatResponse response) {
                try {
                    String finalText = response == null || response.aiMessage() == null
                            ? "" : response.aiMessage().text();
                    if (finalText == null) finalText = "";
                    if (!textStarted && !finalText.isEmpty()) {
                        events.emit(new ModelEvent.TextStarted(TEXT_BLOCK));
                        textStarted = true;
                        text.append(finalText);
                        events.emit(new ModelEvent.TextDelta(TEXT_BLOCK, finalText));
                    }
                    if (textStarted) {
                        events.emit(new ModelEvent.TextEnded(TEXT_BLOCK, text.toString()));
                    }
                    if (reasoningStarted) {
                        events.emit(new ModelEvent.ReasoningEnded(REASONING_BLOCK, reasoning.toString()));
                    }
                    if (response != null && response.aiMessage() != null
                            && response.aiMessage().toolExecutionRequests() != null) {
                        for (ToolExecutionRequest request : response.aiMessage().toolExecutionRequests()) {
                            if (request.id() != null && completedToolCalls.contains(request.id())) continue;
                            emitToolCall(request);
                        }
                    }
                    events.emit(new ModelEvent.Finished(
                            mapFinishReason(response == null ? null : response.finishReason()),
                            mapUsage(response == null ? null : response.tokenUsage()),
                            rawMetadata(response)));
                } finally {
                    streamCallIds.clear();
                    trace(() -> trace.response(200, events.emitted()));
                    events.terminate();
                }
            }

            @Override
            public void onError(Throwable error) {
                try {
                    events.emit(failure(error));
                } finally {
                    streamCallIds.clear();
                    String message = error == null ? "provider error"
                            : (error.getMessage() == null ? error.toString() : error.getMessage());
                    trace(() -> trace.transportFailure(message));
                    events.terminate();
                }
            }
        };
    }

    private static JsonValue rawMetadata(ChatResponse response) {
        if (response == null) return JsonValue.ofNull();
        Map<String, JsonValue> raw = new LinkedHashMap<>();
        raw.put("model", JsonValue.of(response.modelName() == null ? "" : response.modelName()));
        if (response.id() != null && !response.id().isBlank()) {
            raw.put("id", JsonValue.of(response.id()));
        }
        return JsonValue.of(raw);
    }

    /** Tracing must never affect the model path. */
    private void trace(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
        }
    }

    private static ModelEvent.ProviderFailed failure(Throwable error) {
        String message = error == null ? "provider error"
                : (error.getMessage() == null ? error.toString() : error.getMessage());
        return new ModelEvent.ProviderFailed(FailureClassifier.classify(error), message,
                Option.none(), Option.none());
    }

    // ------------------------------------------------------------------ helpers

    private String describeRequest(ChatRequest request, int callIndex) {
        int messages = request.messages() == null ? 0 : request.messages().size();
        int tools = request.parameters() == null || request.parameters().toolSpecifications() == null
                ? 0 : request.parameters().toolSpecifications().size();
        String model = request.parameters() == null ? "" : String.valueOf(request.parameters().modelName());
        return "call#" + callIndex + " model=" + model + " messages=" + messages + " tools=" + tools;
    }

    private void appendSummary(AtomicReference<String> summary, ModelEvent event) {
        if (summary == null) return;
        StringBuilder builder = new StringBuilder(summary.get() == null ? "" : summary.get());
        switch (event) {
            case ModelEvent.TextDelta delta -> builder.append("[text] ").append(delta.text()).append('\n');
            case ModelEvent.ReasoningDelta delta -> builder.append("[reasoning] ").append(delta.text()).append('\n');
            case ModelEvent.ToolCallRequested call -> builder.append("[tool] ")
                    .append(call.name().value()).append(' ').append(call.input()).append('\n');
            case ModelEvent.Finished finished -> builder.append("[finish] ").append(finished.reason())
                    .append(" in=").append(finished.usage().input())
                    .append(" out=").append(finished.usage().output()).append('\n');
            case ModelEvent.ProviderFailed failed -> builder.append("[failure] ")
                    .append(failed.kind()).append(' ').append(failed.message()).append('\n');
            default -> {
            }
        }
        String value = builder.toString();
        summary.set(value.length() > responseMax ? value.substring(0, responseMax) + "…" : value);
    }

    private static FinishReason mapFinishReason(dev.langchain4j.model.output.FinishReason reason) {
        if (reason == null) return FinishReason.UNKNOWN;
        return switch (reason) {
            case STOP -> FinishReason.NORMAL;
            case LENGTH -> FinishReason.LENGTH_LIMIT;
            case CONTENT_FILTER -> FinishReason.CONTENT_FILTER;
            case TOOL_EXECUTION -> FinishReason.NORMAL;
            case OTHER -> FinishReason.UNKNOWN;
        };
    }

    private static TokenCount mapUsage(TokenUsage usage) {
        if (usage == null) return TokenCount.zero();
        long input = usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
        long output = usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
        return TokenCount.of(input, output);
    }

    private static JsonValue parseJson(String text) {
        if (text == null || text.isBlank()) return JsonValue.ofNull();
        var result = Json.parse(text);
        if (result instanceof de.augmentia.oc.engine.core.json.Result.Ok<JsonValue> ok) {
            return ok.value();
        }
        return JsonValue.of(text);
    }

    private static String outcomeText(OutcomePayload outcome) {
        return switch (outcome) {
            case OutcomePayload.Text text -> text.text();
            case OutcomePayload.Json json -> Json.encode(json.value());
            case OutcomePayload.Content content -> {
                StringBuilder builder = new StringBuilder();
                for (var item : content.items()) {
                    if (builder.length() > 0) builder.append('\n');
                    builder.append(item);
                }
                yield builder.toString();
            }
        };
    }

    private static Object toJavaValue(Object value) {
        if (value instanceof JsonValue json) {
            return switch (json) {
                case JsonValue.Null ignored -> null;
                case JsonValue.Bool bool -> bool.value();
                case JsonValue.Num num -> num.value();
                case JsonValue.Str str -> str.value();
                case JsonValue.Arr arr -> arr.values().stream().map(LangChain4jProviderAdapter::toJavaValue).toList();
                case JsonValue.Obj obj -> obj.values().entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,
                                e -> toJavaValue(e.getValue()), (a, b) -> b, LinkedHashMap::new));
            };
        }
        return value;
    }

    private dev.langchain4j.agent.tool.ToolSpecification toToolSpecification(
            de.augmentia.oc.engine.core.contract.tool.ToolDefinition definition) {
        boolean strict = definition.options().strict()
                || ("submit_result".equals(definition.effectiveName()) && strictStructuredOutput());
        return de.augmentia.oc.engine.adapter.langchain4j.tools.ToolSpecifications
                .toToolSpecification(definition, strict);
    }

    private static boolean strictStructuredOutput() {
        String value = System.getProperty("qoc.structured-output.strict");
        if (value == null || value.isBlank()) value = System.getenv("QOC_STRUCTURED_OUTPUT_STRICT");
        return "true".equalsIgnoreCase(value);
    }
}
