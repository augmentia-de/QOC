package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

public final class GateNodeContributor implements NodeContributor {

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("GateNodeContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("gate_test_integrity", new GateTestIntegrity()::handle);
        d.registerHandler("node_gate_test_integrity", new GateTestIntegrity()::handle);
        d.registerHandler("gate_compile_and_unit", new GateCompileAndUnit()::handle);
        d.registerHandler("node_gate_compile_and_unit", new GateCompileAndUnit()::handle);
        d.registerHandler("gate_persistence_and_integration", new GatePersistenceAndIntegration()::handle);
        d.registerHandler("node_gate_persistence_and_integration", new GatePersistenceAndIntegration()::handle);
        d.registerHandler("gate_contract_compatibility", new GateContractCompatibility()::handle);
        d.registerHandler("node_gate_contract_compatibility", new GateContractCompatibility()::handle);
        d.registerHandler("gate_architecture_and_quality", new GateArchitectureAndQuality()::handle);
        d.registerHandler("node_gate_architecture_and_quality", new GateArchitectureAndQuality()::handle);
        d.registerHandler("gate_security_supply_chain", new GateSecuritySupplyChain()::handle);
        d.registerHandler("node_gate_security_supply_chain", new GateSecuritySupplyChain()::handle);
    }
}