package de.augmentia.qoc.workflowrunner.factory.governance;

import de.augmentia.qoc.workflowrunner.factory.delivery.AuditLoggerAndPrCreator;
import de.augmentia.qoc.workflowrunner.factory.delivery.TelemetryCollector;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

public final class GovernanceDeliveryNodeContributor implements NodeContributor {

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

