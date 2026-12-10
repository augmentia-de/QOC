package de.augmentia.qoc.host.config;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.events.QueueManager;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.server.tasks.BasePushNotificationSender;
import org.a2aproject.sdk.server.tasks.InMemoryPushNotificationConfigStore;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationConfigStore;
import org.a2aproject.sdk.server.tasks.PushNotificationUrlValidator;
import org.a2aproject.sdk.server.tasks.TaskStore;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * A2A JSON-RPC server on Spring (S6): the Spring AI Agent A2A server adapter
 * ({@code AgentExecutorAdapter}) can run any Spring {@link org.springframework.ai.agent.Agent};
 * the QOC host keeps its {@code QocAgentExecutor} for the engine bridge and
 * hosts the A2A SDK's container-neutral {@link JSONRPCHandler} on Spring MVC.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "engine.a2a.server.enabled", havingValue = "true")
public class A2AServerConfiguration {

    /** Values the SDK reads but its default provider does not ship in this version. */
    private static final java.util.Map<String, String> SDK_DEFAULTS = java.util.Map.of(
            "a2a.blocking.agent.timeout.seconds", "30",
            "a2a.blocking.consumption.timeout.seconds", "10",
            "a2a.blocking.reconciliation.timeout.seconds", "5",
            "a2a.push-notification.enabled", "false",
            "a2a.request-context.populate-referred-tasks", "false",
            "a2a.authorization.required", "false");

    /** A2A configuration on the Spring environment, with the SDK defaults. */
    @Bean
    public org.a2aproject.sdk.server.config.A2AConfigProvider a2aConfigProvider(
            org.springframework.core.env.Environment environment) {
        var defaults = new org.a2aproject.sdk.server.config.DefaultValuesConfigProvider();
        return new org.a2aproject.sdk.server.config.A2AConfigProvider() {
            @Override
            public String getValue(String name) {
                String value = environment.getProperty(name);
                if (value != null) return value;
                try {
                    return defaults.getValue(name);
                } catch (IllegalArgumentException e) {
                    String fallback = SDK_DEFAULTS.get(name);
                    if (fallback != null) return fallback;
                    throw e;
                }
            }

            @Override
            public java.util.Optional<String> getOptionalValue(String name) {
                String value = environment.getProperty(name);
                if (value != null) return java.util.Optional.of(value);
                try {
                    return defaults.getOptionalValue(name);
                } catch (IllegalArgumentException e) {
                    return java.util.Optional.ofNullable(SDK_DEFAULTS.get(name));
                }
            }
        };
    }

    @Bean(destroyMethod = "shutdown")
    public Executor a2aExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    public MainEventBus a2aMainEventBus() {
        return new MainEventBus();
    }

    @Bean
    public TaskStore a2aTaskStore() {
        return new InMemoryTaskStore();
    }

    @Bean
    public PushNotificationConfigStore a2aPushConfigStore() {
        return new InMemoryPushNotificationConfigStore();
    }

    @Bean
    public QueueManager a2aQueueManager(TaskStore taskStore, MainEventBus eventBus) {
        return new InMemoryQueueManager(
                (org.a2aproject.sdk.server.tasks.TaskStateProvider) taskStore, eventBus);
    }

    @Bean
    public MainEventBusProcessor a2aMainEventBusProcessor(MainEventBus eventBus, TaskStore taskStore,
            PushNotificationConfigStore pushConfigStore, QueueManager queueManager) {
        BasePushNotificationSender sender = new BasePushNotificationSender(pushConfigStore,
                PushNotificationUrlValidator.ALLOW_ALL);
        return new MainEventBusProcessor(eventBus, taskStore, sender, queueManager);
    }

    @Bean
    public RequestHandler a2aRequestHandler(AgentExecutor agentExecutor, TaskStore taskStore,
            QueueManager queueManager, PushNotificationConfigStore pushConfigStore,
            MainEventBusProcessor mainEventBusProcessor, Executor executor,
            ObjectProvider<TaskAuthorizationProvider> authorizationProvider) {
        TaskAuthorizationProvider provider = authorizationProvider.getIfAvailable();
        return DefaultRequestHandler.builder()
                .agentExecutor(agentExecutor)
                .taskStore(taskStore)
                .queueManager(queueManager)
                .pushConfigStore(pushConfigStore)
                .mainEventBusProcessor(mainEventBusProcessor)
                .executor(executor)
                .eventConsumerExecutor(executor)
                .authorizationProvider(provider)
                .authorizationRequired(provider != null)
                .pushNotificationsEnabled(false)
                .build();
    }

    @Bean
    public JSONRPCHandler a2aJsonRpcHandler(AgentCard agentCard, RequestHandler requestHandler,
            Executor executor) {
        return new JSONRPCHandler(agentCard, requestHandler, executor);
    }

    /**
     * The A2A executor from spring-ai-agent: {@code AgentExecutorAdapter} runs
     * any Spring Agent (here the QOC engine agent) as an A2A executor, with
     * interrupt/resume mapping. Primary so the request handler picks it over
     * the legacy {@code QocAgentExecutor}.
     */
    @Bean
    @org.springframework.context.annotation.Primary
    public AgentExecutor a2aAgentExecutorAdapter(
            de.augmentia.qoc.runtime.spring.agent.QocEngineAgent qocEngineAgent) {
        return new org.springframework.ai.agent.a2a.server.AgentExecutorAdapter(
                org.springframework.ai.agent.a2a.server.ConvertingAgent.builder(qocEngineAgent).build());
    }
}
