package de.augmentia.qoc.workflowrunner.factory.governance;

import de.augmentia.qoc.workflowrunner.factory.delivery.AuditLoggerAndPrCreator;
import de.augmentia.qoc.workflowrunner.factory.delivery.TelemetryCollector;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import java.util.Set;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

public final class GovernanceDeliveryNodeContributor implements NodeContributor {

    @Override
    public String contributorId() { return "factory-governance"; }

    @Override
    public String contributorDisplayName() { return "Factory Governance & Delivery Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of(
                "policy_risk_classifier", "node_policy_risk_classifier",
                "audit_logger_and_pr_creator", "node_audit_logger_and_pr_creator",
                "telemetry_collector", "node_telemetry_collector"
        );
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException("GovernanceDeliveryNodeContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("policy_risk_classifier", new PolicyRiskClassifier()::handle);
        d.registerHandler("node_policy_risk_classifier", new PolicyRiskClassifier()::handle);
        d.registerHandler("audit_logger_and_pr_creator", new AuditLoggerAndPrCreator()::handle);
        d.registerHandler("node_audit_logger_and_pr_creator", new AuditLoggerAndPrCreator()::handle);
        d.registerHandler("telemetry_collector", new TelemetryCollector()::handle);
        d.registerHandler("node_telemetry_collector", new TelemetryCollector()::handle);
    }
}

