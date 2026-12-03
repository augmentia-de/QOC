package de.augmentia.qoc.workflowrunner.factory.plan;

import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Node wrapper for {@link PlanValidator}.
 *
 * <p>Accepts the plan either directly in {@code args.data}, as a JSON string
 * (the previous node's text output), or as a parsed top-level input map.</p>
 */
public final class PlanValidatorNode implements NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Map<String, Object> payload = payload(opts, input);
        PlanValidator.Result result = new PlanValidator().validate(payload);

        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("status", result.valid() ? "VALID" : "INVALID");
        structured.put("outcome", result.valid() ? "VALID" : "INVALID");
        structured.put("errors", result.errors());
        structured.put("warnings", result.warnings());
        structured.put("increment_count", result.incrementPlan().size());
        if (result.valid()) {
            structured.put("increment_plan", result.incrementPlan());
        }
        ctx.setNodeOutput(node.id(), structured);

        return new NodeResult(result.valid() ? "VALID" : "INVALID", structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(),
                result.valid() ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE,
                null, "");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> payload(Map<String, Object> opts, String input) {
        Object data = NodeDispatchHelper.optAny(opts, "data", "input_data", "inputData", "plan");
        if (data instanceof Map<?, ?> map) return (Map<String, Object>) map;
        if (data instanceof List<?> list) return Map.of("increment_plan", list);
        if (data instanceof String text && !text.isBlank()) {
            Object parsed = NodeDispatchHelper.tryParseJson(text);
            if (parsed instanceof Map<?, ?> map) return (Map<String, Object>) map;
            if (parsed instanceof List<?> list) return Map.of("increment_plan", list);
        }
        if (opts.containsKey("increment_plan") || opts.containsKey("incrementPlan")) {
            return opts;
        }
        if (input != null && !input.isBlank()) {
            Object parsed = NodeDispatchHelper.tryParseJson(input);
            if (parsed instanceof Map<?, ?> map) return (Map<String, Object>) map;
            if (parsed instanceof List<?> list) return Map.of("increment_plan", list);
        }
        return opts;
    }
}
