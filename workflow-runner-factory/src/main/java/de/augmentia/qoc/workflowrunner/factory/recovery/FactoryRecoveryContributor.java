package de.augmentia.qoc.workflowrunner.factory.recovery;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

public final class FactoryRecoveryContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-recovery"; }

    @Override
    public String contributorDisplayName() { return "Factory Recovery Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of("recovery_applier", "node_recovery_applier");
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("FactoryRecoveryContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("recovery_applier", d::handleRecoveryApplier);
        d.registerHandler("node_recovery_applier", d::handleRecoveryApplier);
    }
}
