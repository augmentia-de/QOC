package de.augmentia.oc.engine.adapter.langchain4j.observability;

import de.augmentia.oc.engine.core.port.runtime.MetricsPort;

import dev.langchain4j.model.chat.listener.ChatModelErrorContext;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.listener.ChatModelRequestContext;
import dev.langchain4j.model.chat.listener.ChatModelResponseContext;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LangChain4j {@link ChatModelListener} that feeds QOC's {@link MetricsPort}.
 *
 * <p>Mapping: request → {@code llm.requests}, response → {@code llm.responses}
 * plus token observations and {@code llm.finish}, error → {@code llm.errors}.
 * Tags carry model, provider and the QOC correlation attributes that the host
 * puts into the LC request attributes ({@link #correlation(String, String)}).</p>
 */
public final class ListenerMetricsBridge implements ChatModelListener {

    public static final String SESSION_ATTRIBUTE = "qoc.session.id";
    public static final String TURN_ATTRIBUTE = "qoc.turn.id";

    private final MetricsPort metrics;

    public ListenerMetricsBridge(MetricsPort metrics) {
        if (metrics == null) throw new IllegalArgumentException("metrics must not be null");
        this.metrics = metrics;
    }

    @Override
    public void onRequest(ChatModelRequestContext context) {
        if (context == null) return;
        metrics.count("llm.requests", 1,
                tags(context.chatRequest(), context.modelProvider(), context.attributes()));
    }

    @Override
    public void onResponse(ChatModelResponseContext context) {
        if (context == null) return;
        Map<String, String> tags = tags(context.chatRequest(), context.modelProvider(), context.attributes());
        metrics.count("llm.responses", 1, tags);
        ChatResponse response = context.chatResponse();
        if (response == null) return;
        if (response.tokenUsage() != null) {
            if (response.tokenUsage().inputTokenCount() != null) {
                metrics.observe("llm.tokens.input", response.tokenUsage().inputTokenCount(), tags);
            }
            if (response.tokenUsage().outputTokenCount() != null) {
                metrics.observe("llm.tokens.output", response.tokenUsage().outputTokenCount(), tags);
            }
        }
        if (response.finishReason() != null) {
            Map<String, String> finishTags = new LinkedHashMap<>(tags);
            finishTags.put("reason", response.finishReason().name());
            metrics.count("llm.finish", 1, Map.copyOf(finishTags));
        }
    }

    @Override
    public void onError(ChatModelErrorContext context) {
        if (context == null) return;
        Map<String, String> tags = new LinkedHashMap<>(
                tags(context.chatRequest(), context.modelProvider(), context.attributes()));
        tags.put("error", context.error() == null ? "unknown" : context.error().getClass().getSimpleName());
        metrics.count("llm.errors", 1, Map.copyOf(tags));
    }

    /** Attributes a host attaches to an LC request so listeners can correlate them. */
    public static Map<Object, Object> correlation(String sessionId, String turnId) {
        Map<Object, Object> attributes = new LinkedHashMap<>();
        if (sessionId != null && !sessionId.isBlank()) attributes.put(SESSION_ATTRIBUTE, sessionId);
        if (turnId != null && !turnId.isBlank()) attributes.put(TURN_ATTRIBUTE, turnId);
        return Map.copyOf(attributes);
    }

    private static Map<String, String> tags(ChatRequest request,
                                           dev.langchain4j.model.ModelProvider provider,
                                           Map<Object, Object> attributes) {
        Map<String, String> tags = new LinkedHashMap<>();
        if (request != null && request.parameters() != null
                && request.parameters().modelName() != null
                && !request.parameters().modelName().isBlank()) {
            tags.put("model", request.parameters().modelName());
        }
        if (provider != null) tags.put("provider", provider.name());
        if (attributes != null) {
            put(tags, "session", attributes.get(SESSION_ATTRIBUTE));
            put(tags, "turn", attributes.get(TURN_ATTRIBUTE));
        }
        return Map.copyOf(tags);
    }

    private static void put(Map<String, String> tags, String key, Object value) {
        if (value != null) tags.put(key, String.valueOf(value));
    }
}
