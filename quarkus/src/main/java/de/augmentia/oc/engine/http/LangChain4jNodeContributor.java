package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.langchain4j.supervisor.LangChain4jSupervisor;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import dev.langchain4j.model.chat.ChatModel;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

/**
 * Registers the LangChain4j supervisor with the workflow dispatcher when a
 * LangChain4j {@link ChatModel} bean exists. The {@code supervisor} node type
 * itself is a built-in; this contributor only supplies the implementation.
 */
@ApplicationScoped
public class LangChain4jNodeContributor implements NodeContributor {

    @Inject
    Instance<ChatModel> chatModel;

    @Override
    public String contributorId() {
        return "langchain4j";
    }

    @Override
    public String contributorDisplayName() {
        return "LangChain4j Nodes";
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher defaultDispatcher)) return;
        if (chatModel == null || chatModel.isUnsatisfied()) return;
        defaultDispatcher.registerSupervisor("langchain4j", new LangChain4jSupervisor(chatModel.get()));
    }
}
