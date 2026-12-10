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
