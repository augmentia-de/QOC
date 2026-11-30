package de.augmentia.qoc.workflowrunner.factory.context;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for project-context (AGENTS.md) nodes.
 */
public final class FactoryContextContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-context"; }

    @Override
    public String contributorDisplayName() { return "Factory Project Context Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of(
                "project_context_writer", "node_project_context_writer"
        );
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("FactoryContextContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("project_context_writer", d::handleProjectContextWriter);
        d.registerHandler("node_project_context_writer", d::handleProjectContextWriter);
    }
}
