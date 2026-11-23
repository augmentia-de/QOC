package de.augmentia.qoc.workflowrunner.factory.governance;

import de.augmentia.qoc.workflowrunner.factory.delivery.AuditLoggerAndPrCreator;
import de.augmentia.qoc.workflowrunner.factory.delivery.TelemetryCollector;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GovernanceDeliveryTest {

    private WorkflowDefinition.Node node(String type, Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("n", type, new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void policyRiskClassifierHighRiskOnMigration(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("modified_files", List.of("src/main/resources/db/migration/V1__x.sql"), "deterministic_recipe", true);
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new PolicyRiskClassifier().handle(node("policy_risk_classifier", workspace, args), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("HIGH_RISK", result.structured().get("final_risk_tier"));
    }

    @Test
    void policyRiskClassifierLowRiskOnDeterministicRecipe(@TempDir Path workspace) throws Exception {
        Map<String, Object> args = Map.of("modified_files", List.of("src/main/java/Foo.java"), "deterministic_recipe", true);
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new PolicyRiskClassifier().handle(node("policy_risk_classifier", workspace, args), def, ctx, "{}");
        assertEquals("LOW_RISK", result.structured().get("final_risk_tier"));
    }

    @Test
    void telemetryCollectorRuns(@TempDir Path workspace) throws Exception {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("startedAtMillis", System.currentTimeMillis() - 1000);
        NodeResult result = new TelemetryCollector().handle(node("telemetry_collector", workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertNotNull(result.structured().get("duration_ms"));
    }

    @Test
    void auditLoggerRecords(@TempDir Path workspace) throws Exception {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = new AuditLoggerAndPrCreator().handle(node("audit_logger_and_pr_creator", workspace, Map.of()), def, ctx, "{}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertNotNull(result.structured().get("audit_id"));
    }
}

