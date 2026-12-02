package de.augmentia.qoc.workflowrunner.factory.intake;

import de.augmentia.qoc.workflowrunner.factory.slicer.SpecCompletenessAndSlicer;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.oc.engine.core.model.TokenCount;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Node handler for the {@code spec_completeness_and_slicer} node type.
 * Checks whether a service spec is complete and slices it into increments.
 * Extracted from {@code DefaultNodeDispatcher} so the factory-specific logic
 * lives in the factory package rather than the generic dispatch harness.
 */
public final class SpecCompletenessAndSlicerNode implements NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = NodeDispatchHelper.tryParseJson(input);
            if (!(parsed instanceof Map<?, ?>)) {
                // Combined workflow: input may be previous node output text.
                // Fall back to initial input from context.
                Object ii = ctx.getInitialInput();
                if (ii == null) ii = ctx.getInitialPrompt();
                if (ii instanceof Map<?, ?>) parsed = ii;
                else if (ii instanceof String s2 && !s2.isBlank()) {
                    Map<String, Object> wrap = new LinkedHashMap<>();
                    wrap.put("spec", s2);
                    parsed = wrap;
                } else if (ii != null) parsed = NodeDispatchHelper.tryParseJson(String.valueOf(ii));
            }
            Map<String, Object> inputData = parsed instanceof Map<?, ?> m
                    ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
            // Orchestrator/tool overrides (service_name, base_package,
            // workspace_path, ...) have the highest priority and must be
            // visible to the deterministic slicer.
            inputData.putAll(opts);
            SpecCompletenessAndSlicer.Result result = new SpecCompletenessAndSlicer().slice(inputData);

            structured.put("outcome", result.outcome());
            structured.put("missing_spec_items", result.missingSpecItems());
            structured.put("increment_plan", result.incrementPlan());
            structured.put("rationale", result.rationale());
            ctx.setNodeOutput(node.id(), structured);

            return "SPEC_COMPLETE".equals(result.outcome())
                    ? new NodeResult("SPEC_COMPLETE", structured)
                    : new NodeResult("SPEC_INCOMPLETE", structured, null,
                            NodeResult.Status.FAILED, null, null,
                            TokenCount.zero(),
                            de.augmentia.qoc.workflowrunner.model.GlobalStatus.AWAITING_INPUT,
                            null, "SPEC_INCOMPLETE");
        } catch (RuntimeException e) {
            structured.put("outcome", "SPEC_INCOMPLETE");
            structured.put("missing_spec_items", List.of("service_spec_ref"));
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("SPEC_INCOMPLETE", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.AWAITING_INPUT,
                    null, "SPEC_INCOMPLETE");
        }
    }
}