package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.contract.provider.GenerationOptions;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.ToolName;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.DefaultChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.CompleteToolCall;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jProviderAdapterTest {

    private static ModelRequest request(List<ModelMessage> messages) {
        return request(messages, Map.of());
    }

    private static ModelRequest request(List<ModelMessage> messages, Map<String, Object> providerOptions) {
        return new ModelRequest(ModelRef.of(ProviderId.create(), ModelId.create()), List.of("system"),
                messages, List.of(), Option.none(), GenerationOptions.defaults(),
                providerOptions, Map.of(), Option.none());
    }

    private static ChatResponse response(String text, dev.langchain4j.model.output.FinishReason reason,
                                         Integer input, Integer output) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(text))
                .finishReason(reason)
                .tokenUsage(new TokenUsage(input, output))
                .modelName("test-model")
                .build();
    }

    @Test
    void mapsEveryMessageVariantToLangChain4j() {
        CallId callId = CallId.create();
        ToolName toolName = new ToolName("read");
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(
                handler -> handler.onCompleteResponse(response("ok", dev.langchain4j.model.output.FinishReason.STOP, 1, 2)));
        LangChain4jProviderAdapter adapter = new LangChain4jProviderAdapter(model);

        adapter.stream(request(List.<ModelMessage>of(
                new ModelMessage.User(List.of(new ModelContent.Text("hello"))),
                new ModelMessage.Assistant(List.of(new ModelContent.Text("hi"),
                        new ModelContent.ToolCall(callId, toolName, JsonValue.of(Map.of("path", JsonValue.of("a.txt")))))),
                new ModelMessage.ToolResult(callId, toolName, new OutcomePayload.Text("content")))),
                null, 0, null).toList();

        List<dev.langchain4j.data.message.ChatMessage> messages = model.lastRequest().messages();
        assertThat(messages).hasSize(4);
        assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
        assertThat(((UserMessage) messages.get(1)).singleText()).isEqualTo("hello");
        AiMessage ai = (AiMessage) messages.get(2);
        assertThat(ai.text()).isEqualTo("hi");
        assertThat(ai.toolExecutionRequests()).hasSize(1);
        assertThat(ai.toolExecutionRequests().getFirst().arguments()).contains("a.txt");
        ToolExecutionResultMessage toolResult = (ToolExecutionResultMessage) messages.get(3);
        assertThat(toolResult.text()).isEqualTo("content");
        assertThat(toolResult.toolName()).isEqualTo("read");
    }

    @Test
    void keepsOriginalToolCallIdAcrossRequests() {
        ToolExecutionRequest providerRequest = ToolExecutionRequest.builder()
                .id("call_provider_1").name("read").arguments("{\"path\":\"a.txt\"}").build();
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(handler -> {
            handler.onCompleteToolCall(new CompleteToolCall(0, providerRequest));
            handler.onCompleteResponse(response("", dev.langchain4j.model.output.FinishReason.TOOL_EXECUTION, 1, 1));
        });
        LangChain4jProviderAdapter adapter = new LangChain4jProviderAdapter(model);

        List<ModelEvent> first = adapter.stream(request(List.of(
                new ModelMessage.User(List.of(new ModelContent.Text("go")))))).toList();
        CallId qocId = first.stream()
                .filter(ModelEvent.ToolCallRequested.class::isInstance)
                .map(ModelEvent.ToolCallRequested.class::cast)
                .findFirst().orElseThrow().callId();

        adapter.stream(request(List.of(
                new ModelMessage.Assistant(List.of(new ModelContent.ToolCall(qocId, new ToolName("read"),
                        JsonValue.of(Map.of())))),
                new ModelMessage.ToolResult(qocId, new ToolName("read"), new OutcomePayload.Text("done")))))
                .toList();

        List<dev.langchain4j.data.message.ChatMessage> messages = model.lastRequest().messages();
        AiMessage assistant = (AiMessage) messages.get(1);
        assertThat(assistant.toolExecutionRequests().getFirst().id()).isEqualTo("call_provider_1");
        ToolExecutionResultMessage toolResult = (ToolExecutionResultMessage) messages.get(2);
        assertThat(toolResult.id()).isEqualTo("call_provider_1");
    }

    @Test
    void reusesCallIdBetweenPartialAndCompleteToolCall() {
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(handler -> {
            handler.onPartialToolCall(dev.langchain4j.model.chat.response.PartialToolCall.builder()
                    .index(0).id("call_x").name("read").partialArguments("{\"pa").build());
            handler.onPartialToolCall(dev.langchain4j.model.chat.response.PartialToolCall.builder()
                    .index(0).id("call_x").name("read").partialArguments("th\"}").build());
            handler.onCompleteToolCall(new CompleteToolCall(0, ToolExecutionRequest.builder()
                    .id("call_x").name("read").arguments("{\"path\":\"x\"}").build()));
            handler.onCompleteResponse(response("", dev.langchain4j.model.output.FinishReason.TOOL_EXECUTION, 0, 0));
        });

        List<ModelEvent> events = new LangChain4jProviderAdapter(model).stream(request(List.of(
                new ModelMessage.User(List.of(new ModelContent.Text("go")))))).toList();

        List<CallId> started = events.stream().filter(ModelEvent.ToolInputStarted.class::isInstance)
                .map(ModelEvent.ToolInputStarted.class::cast).map(ModelEvent.ToolInputStarted::callId).toList();
        assertThat(started).hasSize(1);
        CallId callId = started.getFirst();
        assertThat(events.stream().filter(ModelEvent.ToolInputDelta.class::isInstance)
                .map(ModelEvent.ToolInputDelta.class::cast)
                .map(ModelEvent.ToolInputDelta::callId)).containsOnly(callId);
        assertThat(events.stream().filter(ModelEvent.ToolCallRequested.class::isInstance)
                .map(ModelEvent.ToolCallRequested.class::cast)
                .map(ModelEvent.ToolCallRequested::callId)).containsExactly(callId);
    }

    @Test
    void streamsTextReasoningAndToolEventsInOrder() {
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(handler -> {
            handler.onPartialThinking(new dev.langchain4j.model.chat.response.PartialThinking("think"));
            handler.onPartialResponse("he");
            handler.onPartialResponse("llo");
            handler.onCompleteResponse(response("hello", dev.langchain4j.model.output.FinishReason.STOP, 3, 4));
        });

        List<ModelEvent> events = new LangChain4jProviderAdapter(model).stream(request(List.of(
                new ModelMessage.User(List.of(new ModelContent.Text("go")))))).toList();

        assertThat(events).extracting(e -> e.getClass().getSimpleName()).containsExactly(
                "ReasoningStarted", "ReasoningDelta", "TextStarted", "TextDelta", "TextDelta",
                "TextEnded", "ReasoningEnded", "Finished");
        ModelEvent.Finished finished = (ModelEvent.Finished) events.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.NORMAL);
        assertThat(finished.usage().input()).isEqualTo(3);
        assertThat(finished.usage().output()).isEqualTo(4);
    }

    @Test
    void errorMidStreamBecomesProviderFailed() {
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(handler -> {
            handler.onPartialResponse("partial");
            handler.onError(new dev.langchain4j.exception.RateLimitException("slow down"));
        });

        List<ModelEvent> events = new LangChain4jProviderAdapter(model).stream(request(List.of(
                new ModelMessage.User(List.of(new ModelContent.Text("go")))))).toList();

        assertThat(events.getLast()).isInstanceOf(ModelEvent.ProviderFailed.class);
        ModelEvent.ProviderFailed failed = (ModelEvent.ProviderFailed) events.getLast();
        assertThat(failed.kind()).isInstanceOf(de.augmentia.oc.engine.core.contract.provider.FailureKind.RateLimited.class);
        assertThat(events).noneMatch(ModelEvent.Finished.class::isInstance);
    }

    @Test
    void mergesModelDefaultsWithRequestParameters() {
        ChatRequestParameters defaults = DefaultChatRequestParameters.builder()
                .modelName("default-model").temperature(0.2).build();
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(
                handler -> handler.onCompleteResponse(response("ok", dev.langchain4j.model.output.FinishReason.STOP, 0, 0)),
                defaults);
        LangChain4jProviderAdapter adapter = new LangChain4jProviderAdapter(model);

        adapter.stream(request(List.of(new ModelMessage.User(List.of(new ModelContent.Text("go"))))))
                .toList();

        ChatRequestParameters parameters = model.lastRequest().parameters();
        assertThat(parameters.modelName()).isEqualTo("default-model");
        assertThat(parameters.temperature()).isEqualTo(0.2);
    }

    @Test
    void passesProviderOptionsAsOpenAiCustomParameters() {
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(
                handler -> handler.onCompleteResponse(response("ok", dev.langchain4j.model.output.FinishReason.STOP, 0, 0)));
        LangChain4jProviderAdapter adapter = new LangChain4jProviderAdapter(model);

        adapter.stream(request(List.of(new ModelMessage.User(List.of(new ModelContent.Text("go")))),
                Map.of("seed", 42L, "reasoning_effort", "low"))).toList();

        ChatRequestParameters parameters = model.lastRequest().parameters();
        assertThat(parameters).isInstanceOf(dev.langchain4j.model.openai.OpenAiChatRequestParameters.class);
        Map<String, Object> custom =
                ((dev.langchain4j.model.openai.OpenAiChatRequestParameters) parameters).customParameters();
        assertThat(custom).containsEntry("reasoning_effort", "low");
        assertThat(custom.get("seed")).isEqualTo(42L);
    }

    @Test
    void emitsRequestEventWithCallIndexAndFillsSummary() {
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(
                handler -> handler.onCompleteResponse(response("hello", dev.langchain4j.model.output.FinishReason.STOP, 1, 1)));
        List<ModelEvent> sinkEvents = new ArrayList<>();
        AtomicReference<String> summary = new AtomicReference<>();

        new LangChain4jProviderAdapter(model)
                .stream(request(List.of(new ModelMessage.User(List.of(new ModelContent.Text("go"))))),
                        sinkEvents::add, 3, summary)
                .toList();

        assertThat(sinkEvents).hasSize(1);
        assertThat(sinkEvents.getFirst()).isInstanceOf(ModelEvent.LlmRequest.class);
        assertThat(((ModelEvent.LlmRequest) sinkEvents.getFirst()).body()).contains("call#3");
        assertThat(summary.get()).contains("[text] hello").contains("[finish] NORMAL");
    }

    @Test
    void concurrentStreamsKeepTheirOwnEvents() throws Exception {
        LangChain4jProviderAdapter adapter = new LangChain4jProviderAdapter(
                new EchoStreamingChatModel());

        List<String> results = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            int index = i;
            Thread thread = Thread.ofVirtual().start(() -> {
                String text = "answer-" + index;
                String collected = adapter.stream(request(List.of(
                                new ModelMessage.User(List.of(new ModelContent.Text("prompt-" + index))))))
                        .filter(ModelEvent.TextDelta.class::isInstance)
                        .map(ModelEvent.TextDelta.class::cast)
                        .map(ModelEvent.TextDelta::text)
                        .reduce("", String::concat);
                results.add(collected);
            });
            threads.add(thread);
        }
        for (Thread thread : threads) thread.join();

        assertThat(results).hasSize(100);
        for (int i = 0; i < 100; i++) {
            assertThat(results).contains("answer-" + i);
        }
    }

    /** Mirrors the last user prompt into the response text. */
    private static final class EchoStreamingChatModel implements dev.langchain4j.model.chat.StreamingChatModel {
        @Override
        public void chat(ChatRequest request, StreamingChatResponseHandler handler) {
            String prompt = ((UserMessage) request.messages().getLast()).singleText();
            String text = prompt.replace("prompt-", "answer-");
            handler.onPartialResponse(text);
            handler.onCompleteResponse(ChatResponse.builder()
                    .aiMessage(AiMessage.from(text))
                    .finishReason(dev.langchain4j.model.output.FinishReason.STOP)
                    .build());
        }
    }

    @Test
    void forwardsTheExchangeToTheOptionalTrace() {
        List<String> calls = new ArrayList<>();
        de.augmentia.oc.engine.core.contract.provider.LlmTrace trace =
                new de.augmentia.oc.engine.core.contract.provider.LlmTrace() {
                    @Override
                    public void request(String endpoint, String body) {
                        calls.add("request:" + endpoint);
                    }

                    @Override
                    public void response(int status, List<ModelEvent> events) {
                        calls.add("response:" + status + ":" + events.size());
                    }

                    @Override
                    public void error(int status, String body) {
                        calls.add("error:" + status);
                    }

                    @Override
                    public void transportFailure(String message) {
                        calls.add("transport:" + message);
                    }
                };
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(handler ->
                handler.onCompleteResponse(ChatResponse.builder()
                        .id("resp-1")
                        .aiMessage(AiMessage.from("hi"))
                        .finishReason(dev.langchain4j.model.output.FinishReason.STOP)
                        .build()));

        List<ModelEvent> events = new LangChain4jProviderAdapter(model, null, Map.of(), trace)
                .stream(request(List.of(new ModelMessage.User(List.of(new ModelContent.Text("go"))))))
                .toList();

        assertThat(calls).anyMatch(call -> call.equals("request:langchain4j"));
        assertThat(calls).anyMatch(call -> call.startsWith("response:200:"));
        ModelEvent.Finished finished = (ModelEvent.Finished) events.getLast();
        assertThat(finished.raw().toString()).contains("resp-1");
    }

    @Test
    void traceRecordsTransportFailures() {
        List<String> calls = new ArrayList<>();
        de.augmentia.oc.engine.core.contract.provider.LlmTrace trace =
                new de.augmentia.oc.engine.core.contract.provider.LlmTrace() {
                    @Override
                    public void request(String endpoint, String body) {
                    }

                    @Override
                    public void response(int status, List<ModelEvent> events) {
                    }

                    @Override
                    public void error(int status, String body) {
                    }

                    @Override
                    public void transportFailure(String message) {
                        calls.add("transport:" + message);
                    }
                };
        ScriptedStreamingChatModel model = new ScriptedStreamingChatModel(
                handler -> handler.onError(new IllegalStateException("socket closed")));

        new LangChain4jProviderAdapter(model, null, Map.of(), trace)
                .stream(request(List.of(new ModelMessage.User(List.of(new ModelContent.Text("go"))))))
                .toList();

        assertThat(calls).containsExactly("transport:socket closed");
    }

    @Test
    void classifiesContextOverflowOnlyForNarrowPatterns() {
        assertThat(FailureClassifier.classify(
                new dev.langchain4j.exception.InvalidRequestException(
                        "This model's maximum context length is 8192 tokens")))
                .isEqualTo(new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidRequest(
                        de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification.CONTEXT_OVERFLOW));
        assertThat(FailureClassifier.classify(
                new dev.langchain4j.exception.InvalidRequestException("unknown field 'foo'")))
                .isEqualTo(new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidRequest(
                        de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification.OTHER));
    }
}
