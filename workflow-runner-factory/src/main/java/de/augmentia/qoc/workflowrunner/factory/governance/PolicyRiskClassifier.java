package de.augmentia.qoc.workflowrunner.factory.governance;

import de.augmentia.qoc.workflowrunner.factory.gate.GateOptions;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PolicyRiskClassifier implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "policy_risk_classifier";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        try {
            FactoryPolicy policy = (opts.get("policy") instanceof FactoryPolicy p) ? p : FactoryPolicy.load(de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());

            List<String> modifiedFiles = GateOptions.stringList(opts, "modified_files", "modifiedFiles");
            Map<String, Object> contractDiff = readMap(opts, "contract_diff_report", "contractDiffReport");
            Map<String, Object> schemaMigration = readMap(opts, "schema_migration_report", "schemaMigrationReport");
            List<Object> gateResults = readList(opts, "gate_results", "gateResults");
            boolean deterministicRecipe = GateOptions.boolValue(opts, "deterministic_recipe", false);

            metrics.put("modified_files", modifiedFiles.size());
            metrics.put("gate_results", gateResults.size());

            List<String> triggeredRules = new ArrayList<>();
            boolean highRisk = false;

            // Flyway migration changed.
            for (String f : modifiedFiles) {
                String lower = f.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("db/migration") || lower.contains("db\\migration")) {
                    highRisk = true;
                    triggeredRules.add("path_matches: src/main/resources/db/migration/**");
                }
                if (lower.contains("/security/") || lower.contains("\\security\\")) {
                    highRisk = true;
                    triggeredRules.add("path_matches: **/security/**");
                }
            }

            // Contract breaking change.
            Object breaking = contractDiff.get("breaking");
            if (breaking == null) breaking = contractDiff.get("breaking_changes");
            if (Boolean.TRUE.equals(breaking) || "true".equalsIgnoreCase(String.valueOf(breaking))) {
                highRisk = true;
                triggeredRules.add("gate_event: CONTRACT_SCHEMA_MODIFIED");
            }

            // Schema migration destructive.
            Object destructive = schemaMigration.get("destructive");
            if (Boolean.TRUE.equals(destructive)) {
                highRisk = true;
                triggeredRules.add("gate_event: KAFKA_TOPIC_CONFIG_MODIFIED");
            }

            String riskTier;
            if (highRisk) {
                riskTier = "HIGH_RISK";
            } else if (deterministicRecipe && gateResults.stream().allMatch(g -> {
                if (g instanceof Map<?, ?> m) {
                    Object s = m.get("gate_status");
                    return s == null || "PASS".equalsIgnoreCase(String.valueOf(s));
                }
                return true;
            })) {
                riskTier = "LOW_RISK";
            } else {
                riskTier = "MEDIUM_RISK";
            }

            List<String> approvers = policy.riskClassification().approvalRouting()
                    .getOrDefault(riskTier, List.of());

            boolean hitlRequired = "HIGH_RISK".equals(riskTier) || !triggeredRules.isEmpty();
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("status", "CLASSIFIED");
            structured.put("final_risk_tier", riskTier);
            structured.put("hitl_required", hitlRequired);
            structured.put("required_approver_roles", approvers);
            structured.put("triggered_rules", new ArrayList<>(triggeredRules));
            structured.put("diagnostics", diagnostics);

            de.augmentia.qoc.workflowrunner.runner.WorkflowContext ctxLocal = ctx;
            ctxLocal.setNodeOutput(node.id(), structured);
            ctxLocal.setState("hitl_required", hitlRequired);

            de.augmentia.qoc.workflowrunner.model.GlobalStatus gs =
                    "HIGH_RISK".equals(riskTier) ? de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED
                            : de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS;
            return new NodeResult("CLASSIFIED", structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(), gs, null, "");
        } catch (RuntimeException e) {
            diagnostics.add("classifier error: " + e.getMessage());
            Map<String, Object> structured = new LinkedHashMap<>();
            structured.put("status", "CLASSIFIED");
            structured.put("final_risk_tier", "MEDIUM_RISK");
            structured.put("hitl_required", false);
            structured.put("required_approver_roles", List.of());
            structured.put("triggered_rules", List.of());
            structured.put("diagnostics", diagnostics);
            ctx.setNodeOutput(node.id(), structured);
            ctx.setState("hitl_required", false);
            return new NodeResult("CLASSIFIED", structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readMap(Map<String, Object> opts, String... names) {
        Object v = GateOptions.opt(opts, names);
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        }
        if (v instanceof String s && !s.isBlank()) {
            try {
                Object parsed = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(s, Object.class);
                if (parsed instanceof Map<?, ?> m) {
                    Map<String, Object> out = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
                    return out;
                }
            } catch (Exception ignored) {
            }
        }
        return new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> readList(Map<String, Object> opts, String... names) {
        Object v = GateOptions.opt(opts, names);
        if (v instanceof List<?> l) return new ArrayList<>(l);
        if (v instanceof String s && !s.isBlank()) {
            try {
                Object parsed = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(s, Object.class);
                if (parsed instanceof List<?> l) return new ArrayList<>(l);
            } catch (Exception ignored) {
            }
        }
        return new ArrayList<>();
    }
}

