package de.augmentia.qoc.workflowrunner.factory.docs;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for docs-lookup nodes (P7.7).
 */
public final class DocsContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-docs"; }

    @Override
    public String contributorDisplayName() { return "Factory Docs Lookup Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of("docs_lookup", "node_docs_lookup");
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("DocsContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("docs_lookup", new DocsLookupNode()::handle);
        d.registerHandler("node_docs_lookup", new DocsLookupNode()::handle);
    }
}
