package de.augmentia.oc.engine.adapter.langchain4j.observability;

import de.augmentia.oc.engine.core.port.runtime.MetricsPort;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.invocation.InvocationParameters;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.DefaultChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.observability.api.event.AiServiceStartedEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ListenerMetricsBridgeTest {

    private static final class RecordingMetrics implements MetricsPort {
        final List<String> counts = new ArrayList<>();
        final List<String> observations = new ArrayList<>();

        @Override
        public void count(String name, long delta, Map<String, String> tags) {
            counts.add(name + " " + delta + " " + tags);
        }

        @Override
        public void observe(String name, long value, Map<String, String> tags) {
            observations.add(name + "=" + value + " " + tags);
        }

        @Override
        public Map<String, Long> snapshot() {
            return Map.of();
        }
    }

    private static ChatRequest request() {
        return ChatRequest.builder()
                .messages(UserMessage.from("hello"))
                .parameters(DefaultChatRequestParameters.builder().modelName("test-model").build())
                .build();
    }

    @Test
    void mapsRequestResponseAndError() {
        RecordingMetrics metrics = new RecordingMetrics();
        ListenerMetricsBridge bridge = new ListenerMetricsBridge(metrics);
        Map<Object, Object> attributes = ListenerMetricsBridge.correlation("session-1", "turn-7");

        bridge.onRequest(new ChatModelRequestContext(request(), ModelProvider.OPEN_AI, attributes));
        bridge.onResponse(new ChatModelResponseContext(
                ChatResponse.builder()
                        .aiMessage(AiMessage.from("ok"))
                        .tokenUsage(new TokenUsage(10, 5))
                        .finishReason(dev.langchain4j.model.output.FinishReason.STOP)
                        .build(),
                request(), ModelProvider.OPEN_AI, attributes));
        bridge.onError(new ChatModelErrorContext(new IllegalStateException("boom"),
                request(), ModelProvider.OPEN_AI, attributes));

        assertThat(metrics.counts).anyMatch(c -> c.startsWith("llm.requests")
                && c.contains("model=test-model") && c.contains("session=session-1")
                && c.contains("turn=turn-7"));
        assertThat(metrics.counts).anyMatch(c -> c.startsWith("llm.responses"));
        assertThat(metrics.counts).anyMatch(c -> c.startsWith("llm.finish") && c.contains("reason=STOP"));
        assertThat(metrics.counts).anyMatch(c -> c.startsWith("llm.errors")
                && c.contains("error=IllegalStateException"));
        assertThat(metrics.observations).anyMatch(o -> o.startsWith("llm.tokens.input=10"))
                .anyMatch(o -> o.startsWith("llm.tokens.output=5"));
    }

    @Test
    void aiServiceListenerRecordsEventsWithSessionCorrelation() {
        RecordingMetrics metrics = new RecordingMetrics();
        InvocationContext context = InvocationContext.builder()
                .invocationId(UUID.randomUUID())
                .interfaceName("qoc")
                .methodName("run")
                .methodArguments(List.of())
                .chatMemoryId("qoc")
                .invocationParameters(InvocationParameters.from(
                        Map.of(ListenerMetricsBridge.SESSION_ATTRIBUTE, "session-9")))
                .timestamp(java.time.Instant.now())
                .build();
        AiServiceStartedEvent event = AiServiceStartedEvent.builder()
                .invocationContext(context)
                .userMessage(UserMessage.from("hi"))
                .build();

        new AiServiceMetricsListener<>(metrics, AiServiceStartedEvent.class).onEvent(event);

        assertThat(metrics.counts).hasSize(1);
        assertThat(metrics.counts.getFirst()).contains("ai_service.events")
                .contains("event=AiServiceStartedEvent").contains("session=session-9");
    }

    @Test
    void correlationOmitsBlankValues() {
        assertThat(ListenerMetricsBridge.correlation(" ", null)).isEmpty();
        assertThat(ListenerMetricsBridge.correlation("s", "t")).hasSize(2);
    }
}
