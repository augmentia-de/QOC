package de.augmentia.qoc.workflowrunner.factory.patch;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for the deterministic change-surface validator.
 */
public final class FactoryChangeContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-change"; }

    @Override
    public String contributorDisplayName() { return "Factory Change Surface Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of("change_surface_validator", "node_change_surface_validator");
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher)) {
            throw new IllegalArgumentException("FactoryChangeContributor requires a DefaultNodeDispatcher");
        }
        ChangeSurfaceValidatorNode handler = new ChangeSurfaceValidatorNode();
        dispatcher.registerHandler("change_surface_validator", handler::handle);
        dispatcher.registerHandler("node_change_surface_validator", handler::handle);
    }
}
