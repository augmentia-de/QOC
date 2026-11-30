package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.model.ErrorCode;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared helpers for building gate node results.
 */
public final class GateSupport {

    private GateSupport() {}

    public static Map<String, Object> structured(String gate, GateStatus status, String failedStage,
                                                List<String> diagnostics, Map<String, Object> metrics) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("gate", gate);
        out.put("gate_status", status == null ? "" : status.wire());
        out.put("failed_stage", failedStage == null ? "" : failedStage);
        out.put("diagnostics", diagnostics == null ? List.of() : List.copyOf(diagnostics));
        if (metrics != null) {
            for (Map.Entry<String, Object> e : metrics.entrySet()) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    public static NodeResult pass(WorkflowDefinition.Node node, WorkflowContext ctx, String gate,
                                 Map<String, Object> structured) {
        ctx.setNodeOutput(node.id(), structured);
        return new NodeResult(gate + ": PASS", structured, null, NodeResult.Status.COMPLETED,
                null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                GlobalStatus.SUCCESS, null, "");
    }

    public static NodeResult fail(WorkflowDefinition.Node node, WorkflowContext ctx, String gate,
                                 GateStatus status, String failedStage, List<String> diagnostics,
                                 Map<String, Object> metrics, ErrorCode errorCode,
                                 GlobalStatus globalStatus) {
        Map<String, Object> structured = structured(gate, status, failedStage, diagnostics, metrics);
        ctx.setNodeOutput(node.id(), structured);
        String text = gate + ": " + (status == null ? "" : status.wire())
                + (failedStage == null || failedStage.isBlank() ? "" : " at " + failedStage);
        String fingerprint = gate + ":" + (status == null ? "" : status.wire())
                + ":" + (diagnostics == null ? 0 : diagnostics.hashCode());
        return new NodeResult(text, structured, null, NodeResult.Status.FAILED,
                null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                globalStatus, errorCode, fingerprint);
    }
}