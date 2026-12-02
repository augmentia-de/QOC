package de.augmentia.qoc.workflowrunner.factory.intake;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for factory intake & analysis nodes.
 * Can be disabled via {@link #enabled()} or excluded from the classpath.
 */
import de.augmentia.qoc.workflowrunner.factory.intake.SpecCompletenessAndSlicerNode;

public final class FactoryIntakeContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-intake"; }

    @Override
    public String contributorDisplayName() { return "Factory Intake & Analysis Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of(
                "policy_intake_validator", "node_policy_intake_validator",
                "spec_completeness_and_slicer", "node_spec_completeness_and_slicer",
                "shared_asset_discovery", "node_shared_asset_discovery",
                "lst_and_dependency_analyzer", "node_lst_and_dependency_analyzer"
        );
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("FactoryIntakeContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("policy_intake_validator", d::handlePolicyIntakeValidator);
        d.registerHandler("node_policy_intake_validator", d::handlePolicyIntakeValidator);
        d.registerHandler("spec_completeness_and_slicer", new SpecCompletenessAndSlicerNode()::handle);
        d.registerHandler("node_spec_completeness_and_slicer", new SpecCompletenessAndSlicerNode()::handle);
        d.registerHandler("shared_asset_discovery", d::handleSharedAssetDiscovery);
        d.registerHandler("node_shared_asset_discovery", d::handleSharedAssetDiscovery);
        d.registerHandler("lst_and_dependency_analyzer", new LstAndDependencyAnalyzerNode()::handle);
        d.registerHandler("node_lst_and_dependency_analyzer", new LstAndDependencyAnalyzerNode()::handle);
    }
}
