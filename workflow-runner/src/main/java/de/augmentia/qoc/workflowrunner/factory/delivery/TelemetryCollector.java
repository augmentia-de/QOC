package de.augmentia.qoc.workflowrunner.factory.delivery;

import de.augmentia.qoc.workflowrunner.factory.gate.GateOptions;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TelemetryCollector implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "telemetry_collector";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        try {
            long startedAt = 0L;
            Object sa = ctx.getState("startedAtMillis");
            if (sa instanceof Number n) startedAt = n.longValue();
            if (startedAt == 0L) {
                startedAt = GateOptions.doubleValue(opts, "started_at_millis", 0.0) > 0
                        ? (long) GateOptions.doubleValue(opts, "started_at_millis", 0.0) : System.currentTimeMillis();
            }
            long durationMs = System.currentTimeMillis() - startedAt;
            if (durationMs < 0) durationMs = 0;

            List<Object> gateResults = GateOptions.stringList(opts, "gate_results", "gateResults").stream().map(s -> s).toList().isEmpty()
                    ? new ArrayList<>() : new ArrayList<>();
            Object gr = GateOptions.opt(opts, "gate_results", "gateResults");
            if (gr instanceof List<?> l) gateResults = new ArrayList<>(l);

            int totalGates = gateResults.size();
            int failedGates = 0;
            for (Object g : gateResults) {
                if (g instanceof Map<?, ?> m) {
                    Object s = m.get("gate_status");
                    if (s != null && !"PASS".equalsIgnoreCase(String.valueOf(s))) failedGates++;
                }
            }
            double gateErrorRate = totalGates == 0 ? 0.0 : (double) failedGates / totalGates;

            int smellDelta = GateOptions.intValue(opts, "smell_delta", 0);
            int churn = GateOptions.intValue(opts, "churn", 0);
            int copies = GateOptions.intValue(opts, "copies", 0);
            double tokenCost = GateOptions.doubleValue(opts, "token_cost", 0.0);
            double runnerCost = GateOptions.doubleValue(opts, "runner_cost", 0.0);

            metrics.put("duration_ms", durationMs);
            metrics.put("gate_total", totalGates);
            metrics.put("gate_failed", failedGates);
            metrics.put("gate_error_rate", Math.round(gateErrorRate * 1000.0) / 1000.0);
            metrics.put("smell_delta", smellDelta);
            metrics.put("churn", churn);
            metrics.put("copies", copies);
            metrics.put("token_cost", tokenCost);
            metrics.put("runner_cost", runnerCost);

            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("duration_ms", durationMs);
            structured.put("gate_error_rate", Math.round(gateErrorRate * 1000.0) / 1000.0);
            structured.put("smell_delta", smellDelta);
            structured.put("churn_vs_copies", Map.of("churn", churn, "copies", copies));
            structured.put("costs", Map.of("token", tokenCost, "runner", runnerCost));
            structured.put("diagnostics", diagnostics);

            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("telemetry collected", structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
        } catch (RuntimeException e) {
            diagnostics.add("telemetry error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("diagnostics", diagnostics);
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("telemetry error", structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
        }
    }
}

