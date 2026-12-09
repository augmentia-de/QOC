package de.augmentia.oc.engine.adapter.langchain4j.observability;

import de.augmentia.oc.engine.core.port.runtime.MetricsPort;

import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.observability.api.event.AiServiceEvent;
import dev.langchain4j.observability.api.listener.AiServiceListener;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LangChain4j {@link AiServiceListener} that records one counter per event
 * class ({@code ai_service.events}) with session correlation when the host
 * provided it through the invocation parameters.
 */
public final class AiServiceMetricsListener<T extends AiServiceEvent> implements AiServiceListener<T> {

    private final MetricsPort metrics;
    private final Class<T> eventClass;

    public AiServiceMetricsListener(MetricsPort metrics, Class<T> eventClass) {
        if (metrics == null || eventClass == null) {
            throw new IllegalArgumentException("metrics and eventClass must not be null");
        }
        this.metrics = metrics;
        this.eventClass = eventClass;
    }

    @Override
    public Class<T> getEventClass() {
        return eventClass;
    }

    @Override
    public void onEvent(T event) {
        Map<String, String> tags = new LinkedHashMap<>();
        tags.put("event", eventClass.getSimpleName());
        InvocationContext context = event == null ? null : event.invocationContext();
        if (context != null && context.invocationParameters() != null) {
            Object session = context.invocationParameters()
                    .get(ListenerMetricsBridge.SESSION_ATTRIBUTE);
            if (session != null) tags.put("session", String.valueOf(session));
        }
        metrics.count("ai_service.events", 1, Map.copyOf(tags));
    }
}
