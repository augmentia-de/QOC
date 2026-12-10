package de.augmentia.qoc.host.config;

import de.augmentia.oc.engine.http.Engine;
import de.augmentia.qoc.host.agent.EngineAgentRuntime;
import de.augmentia.qoc.runtime.spring.agent.QocEngineAgent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Exposes the QOC engine as a Spring AI Agent, so the spring-ai-agent feature
 * stack (pipeline hooks, interceptors, checkpoint, A2A server adapter) applies
 * to QOC runs.
 */
@Configuration(proxyBeanMethods = false)
public class QocAgentConfiguration {

    @Bean
    public EngineAgentRuntime engineAgentRuntime(Engine engine) {
        return new EngineAgentRuntime(engine);
    }

    @Bean
    public QocEngineAgent qocEngineAgent(EngineAgentRuntime runtime) {
        return QocEngineAgent.builder(runtime).build();
    }
}
