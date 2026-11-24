package de.augmentia.qoc.workflowrunner.factory.scaffold;

import de.augmentia.qoc.workflowrunner.factory.openrewrite.OpenRewriteExecutor;
import de.augmentia.qoc.workflowrunner.factory.scaffold.Scaffolder;
import de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for factory scaffold & transform nodes.
 */
public final class FactoryScaffoldContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-scaffold"; }

    @Override
    public String contributorDisplayName() { return "Factory Scaffold & Transform Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of(
                "deterministic_scaffolder", "node_deterministic_scaffolder",
                "openrewrite_executor", "node_openrewrite_executor",
                "test_integrity_snapshot", "node_test_integrity_snapshot"
        );
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("FactoryScaffoldContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("deterministic_scaffolder", d::handleScaffolder);
        d.registerHandler("node_deterministic_scaffolder", d::handleScaffolder);
        d.registerHandler("openrewrite_executor", d::handleOpenRewriteExecutor);
        d.registerHandler("node_openrewrite_executor", d::handleOpenRewriteExecutor);
        d.registerHandler("test_integrity_snapshot", d::handleTestIntegritySnapshot);
        d.registerHandler("node_test_integrity_snapshot", d::handleTestIntegritySnapshot);
    }
}
