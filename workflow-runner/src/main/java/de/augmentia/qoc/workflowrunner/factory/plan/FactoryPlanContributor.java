package de.augmentia.qoc.workflowrunner.factory.plan;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor for deterministic plan validation.
 */
public final class FactoryPlanContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-plan"; }

    @Override
    public String contributorDisplayName() { return "Factory Plan Validation Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of("plan_validator", "node_plan_validator");
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher)) {
            throw new IllegalArgumentException("FactoryPlanContributor requires a DefaultNodeDispatcher");
        }
        PlanValidatorNode handler = new PlanValidatorNode();
        dispatcher.registerHandler("plan_validator", handler::handle);
        dispatcher.registerHandler("node_plan_validator", handler::handle);
    }
}
