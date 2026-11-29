package de.augmentia.qoc.workflowrunner.factory.patch;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for the factory patch applier node.
 */
public final class FactoryPatchContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-patch"; }

    @Override
    public String contributorDisplayName() { return "Factory Patch Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of("patch_applier", "node_patch_applier");
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("FactoryPatchContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("patch_applier", d::handlePatchApplier);
        d.registerHandler("node_patch_applier", d::handlePatchApplier);
    }
}
