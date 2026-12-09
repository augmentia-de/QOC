package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.langchain4j.observability.AiServiceMetricsListener;
import de.augmentia.oc.engine.adapter.langchain4j.observability.ListenerMetricsBridge;
import de.augmentia.oc.engine.core.port.runtime.MetricsPort;

import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.observability.api.event.AiServiceCompletedEvent;
import dev.langchain4j.observability.api.event.AiServiceErrorEvent;
import dev.langchain4j.observability.api.event.AiServiceStartedEvent;
import dev.langchain4j.observability.api.listener.AiServiceListener;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

/**
 * Exposes the LangChain4j observability bridges as CDI beans. The Quarkus
 * LangChain4j extension picks up {@link ChatModelListener} and
 * {@link AiServiceListener} beans and registers them with the models it
 * builds; Micrometer stays wired in the Quarkus module only.
 */
@ApplicationScoped
public class ObservabilityBeans {

    @Inject
    MetricsPort metrics;

    @Produces
    @ApplicationScoped
    public ChatModelListener chatModelListener() {
        return new ListenerMetricsBridge(metrics);
    }

    @Produces
    @ApplicationScoped
    public AiServiceListener<AiServiceStartedEvent> aiServiceStartedListener() {
        return new AiServiceMetricsListener<>(metrics, AiServiceStartedEvent.class);
    }

    @Produces
    @ApplicationScoped
    public AiServiceListener<AiServiceCompletedEvent> aiServiceCompletedListener() {
        return new AiServiceMetricsListener<>(metrics, AiServiceCompletedEvent.class);
    }

    @Produces
    @ApplicationScoped
    public AiServiceListener<AiServiceErrorEvent> aiServiceErrorListener() {
        return new AiServiceMetricsListener<>(metrics, AiServiceErrorEvent.class);
    }
}
