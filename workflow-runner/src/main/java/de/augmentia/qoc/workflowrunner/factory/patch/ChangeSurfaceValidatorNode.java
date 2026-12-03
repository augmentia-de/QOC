package de.augmentia.qoc.workflowrunner.factory.patch;

import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Node wrapper for {@link ChangeSurfaceValidator}.
 */
public final class ChangeSurfaceValidatorNode implements NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Path workspace = NodeDispatchHelper.workspace(opts);
        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, opts);

        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("status", result.valid() ? "VALID" : "INVALID");
        structured.put("outcome", result.valid() ? "VALID" : "INVALID");
        structured.put("errors", result.errors());
        structured.put("warnings", result.warnings());
        structured.put("actual_changed_files", result.actualChangedFiles());
        structured.put("reported_changed_files", result.reportedChangedFiles());
        structured.put("changed_file_count", result.actualChangedFiles().size());
        ctx.setNodeOutput(node.id(), structured);

        return new NodeResult(result.valid() ? "VALID" : "INVALID", structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(),
                result.valid() ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE,
                null, "");
    }
}
