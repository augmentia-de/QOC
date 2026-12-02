package de.augmentia.qoc.workflowrunner.factory.recovery;

import de.augmentia.qoc.workflowrunner.factory.gate.GateOptions;
import de.augmentia.qoc.workflowrunner.factory.gate.GateStatus;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic triage for a failed gate result.
 *
 * <p>Classifies a gate failure into one of five classes so that the recovery
 * loop does not blindly repair code when the verifier or the environment is
 * the actual problem.</p>
 *
 * <ul>
 *   <li>{@code CODE_DEFECT} — compile/test failure with a valid command.</li>
 *   <li>{@code GATE_CONFIG} — missing workspace/command/report/baseline.</li>
 *   <li>{@code ENVIRONMENT} — tool missing, timeout, port, network.</li>
 *   <li>{@code FLAKY} — transient failure (timeout with valid command).</li>
 *   <li>{@code POLICY} — path-policy, secret, license, reward-hacking.</li>
 * </ul>
 */
public final class GateFailureTriage implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions.from(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        String gateStatus = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions.string(opts, "gate_status", "gateStatus", "status");
        String failedStage = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions.string(opts, "failed_stage", "failedStage");
        String command = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions.string(opts, "command", "build_command", "buildCommand");
        String workspace = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions
                .workspaceString(opts, "workspace", "workspace_path", "workspacePath");
        Object diagObj = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions.opt(opts, "diagnostics");
        List<String> diagnostics = new ArrayList<>();
        if (diagObj instanceof List<?> l) {
            for (Object o : l) if (o != null) diagnostics.add(String.valueOf(o));
        } else if (diagObj instanceof String s && !s.isBlank()) {
            diagnostics.add(s);
        }
        // Also check node output for diagnostics.
        if (diagnostics.isEmpty()) {
            Object no = ctx.getNodeOutput(GateOptions.string(opts, "gate_ref", "gateRef"));
            if (no instanceof Map<?, ?> m) {
                Object d = m.get("diagnostics");
                if (d instanceof List<?> l) {
                    for (Object o : l) if (o != null) diagnostics.add(String.valueOf(o));
                }
                if (gateStatus.isBlank()) {
                    Object gs = m.get("gate_status");
                    if (gs != null) gateStatus = String.valueOf(gs);
                }
                if (command.isBlank()) {
                    Object c = m.get("command");
                    if (c != null) command = String.valueOf(c);
                }
                if (workspace.isBlank()) {
                    Object w = m.get("workspace");
                    if (w != null) workspace = String.valueOf(w);
                }
            }
        }

        String triageClass;
        String recommendedAction;
        boolean retryAllowed;

        String upper = gateStatus.toUpperCase(java.util.Locale.ROOT);
        String diagText = String.join(" ", diagnostics).toLowerCase(java.util.Locale.ROOT);

        if (upper.contains("REWARD_HACKING") || upper.contains("SECRET") || upper.contains("LICENSE")
                || upper.contains("POLICY") || upper.contains("BREAKING") || upper.contains("CRITICAL")
                || upper.contains("VULNERABILITY")) {
            triageClass = "POLICY";
            recommendedAction = "HITL: Policy-Verletzung prüfen, kein Code-Repair.";
            retryAllowed = false;
        } else if (diagText.contains("workspace_path is required") || diagText.contains("no build file")
                || diagText.contains("no command configured") || diagText.contains("not installed")
                || diagText.contains("baseline file not found") || diagText.contains("skipped (no command")
                || diagText.contains("skipped (missing")) {
            triageClass = "GATE_CONFIG";
            recommendedAction = "Gate-Konfiguration korrigieren (workspace/command/report).";
            retryAllowed = false;
        } else if (diagText.contains("timed out") || diagText.contains("timeout")
                || diagText.contains("port") || diagText.contains("network")
                || diagText.contains("connection") || diagText.contains("no such file")
                || diagText.contains("permission denied")) {
            triageClass = "ENVIRONMENT";
            recommendedAction = "Umgebung prüfen (Tool, Port, Netzwerk, Berechtigung).";
            retryAllowed = false;
        } else if ("TIMEOUT".equals(upper) && !command.isBlank()) {
            triageClass = "FLAKY";
            recommendedAction = "Begrenzter Retry (transienter Fehler).";
            retryAllowed = true;
        } else {
            triageClass = "CODE_DEFECT";
            recommendedAction = "Code-Repair erlaubt (Compile/Test-Fehler mit gültigem Command).";
            retryAllowed = true;
        }

        structured.put("triage_class", triageClass);
        structured.put("recommended_action", recommendedAction);
        structured.put("retry_allowed", retryAllowed);
        structured.put("gate_status", gateStatus);
        structured.put("failed_stage", failedStage);
        structured.put("command", command);
        structured.put("workspace", workspace);
        structured.put("diagnostics", diagnostics);
        structured.put("evidence", diagnostics.isEmpty() ? "no diagnostics" : String.join("; ", diagnostics));
        ctx.setNodeOutput(node.id(), structured);
        return new NodeResult("triage: " + triageClass, structured);
    }
}
