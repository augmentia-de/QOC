package de.augmentia.qoc.workflowrunner.factory.delivery;

import de.augmentia.qoc.workflowrunner.factory.gate.GateOptions;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AuditLoggerAndPrCreator implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "audit_logger_and_pr_creator";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        try {
            Path workspace = null;
            try { workspace = GateOptions.workspace(opts); } catch (IllegalArgumentException ignored) { }

            String runId = GateOptions.string(opts, "run_id", "runId");
            if (runId.isBlank()) runId = String.valueOf(ctx.getState("runId") == null ? "" : ctx.getState("runId"));
            String workflowId = GateOptions.string(opts, "workflow_id", "workflowId");
            if (workflowId.isBlank()) workflowId = def.id();

            List<String> commitShas = GateOptions.stringList(opts, "commit_shas", "commitShas");
            List<String> recipeVersions = GateOptions.stringList(opts, "recipe_versions", "recipeVersions");
            List<String> promptVersions = GateOptions.stringList(opts, "prompt_versions", "promptVersions");
            List<String> toolCalls = GateOptions.stringList(opts, "tool_calls", "toolCalls");
            List<Object> gateResultsRaw = new ArrayList<>();
            Object gr = GateOptions.opt(opts, "gate_results", "gateResults");
            if (gr instanceof List<?> l) gateResultsRaw.addAll(l);
            List<Map<String, Object>> gateResults = new ArrayList<>();
            for (Object o : gateResultsRaw) {
                if (o instanceof Map<?, ?> m) {
                    Map<String, Object> mm = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) if (e.getKey() != null) mm.put(String.valueOf(e.getKey()), e.getValue());
                    gateResults.add(mm);
                }
            }
            String riskTier = GateOptions.string(opts, "risk_tier", "riskTier");
            if (riskTier.isBlank()) riskTier = "LOW_RISK";

            String auditLogPath = GateOptions.string(opts, "audit_log_path", "auditLogPath");
            Path logFile = (auditLogPath.isBlank() || workspace == null) ? null
                    : GateOptions.resolve(workspace, auditLogPath);
            AuditLogger logger = new AuditLogger(logFile);

            String auditId = "audit-" + System.currentTimeMillis();
            AuditRecord record = new AuditRecord(auditId, runId, workflowId, commitShas, recipeVersions,
                    promptVersions, toolCalls, gateResults, riskTier, java.time.Instant.now());
            logger.record(record);

            metrics.put("audit_id", auditId);
            metrics.put("records", logger.size());

            boolean createPr = GateOptions.boolValue(opts, "create_pr", false);
            String prUrl = "";
            if (createPr && workspace != null) {
                PrCreator.Result pr = PrCreator.create(workspace, opts);
                prUrl = pr.prUrl();
                diagnostics.addAll(pr.diagnostics());
                metrics.put("branch", pr.branch());
                metrics.put("commit_sha", pr.commitSha());
            }

            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("audit_id", auditId);
            structured.put("run_id", runId);
            structured.put("workflow_id", workflowId);
            structured.put("risk_tier", riskTier);
            structured.put("pr_url", prUrl);
            structured.put("diagnostics", diagnostics);

            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("audit logged", structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
        } catch (RuntimeException e) {
            diagnostics.add("audit error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("diagnostics", diagnostics);
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("audit error", structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
        }
    }
}

