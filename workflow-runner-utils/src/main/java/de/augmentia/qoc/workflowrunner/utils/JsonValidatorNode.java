package de.augmentia.qoc.workflowrunner.utils;

import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.*;

public final class JsonValidatorNode implements NodeHandler {
    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
        String schemaStr = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
            de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(opts, "schema", "schema_path", "schemaPath"), "");
        String dataStr = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
            de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(opts, "data", "input_data", "inputData"), input);

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode dataNode = mapper.readTree(dataStr);

            if (schemaStr.isBlank()) {
                structured.put("status", "VALID");
                structured.put("outcome", "VALID");
                structured.put("message", "No schema provided, data parsed successfully");
                ctx.setNodeOutput(node.id(), structured);
                return new NodeResult("VALID", structured, null, NodeResult.Status.COMPLETED,
                        null, null, TokenCount.zero(), GlobalStatus.SUCCESS, null, "");
            }

            JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
            JsonSchema schema = factory.getSchema(schemaStr);
            Set<ValidationMessage> errors = schema.validate(dataNode);

            if (errors.isEmpty()) {
                structured.put("status", "VALID");
                structured.put("outcome", "VALID");
                structured.put("message", "Data validates against schema");
            } else {
                List<String> errorMessages = new ArrayList<>();
                for (ValidationMessage e : errors) {
                    errorMessages.add(e.getMessage());
                }
                structured.put("status", "INVALID");
                structured.put("outcome", "INVALID");
                structured.put("errors", errorMessages);
                structured.put("error_count", errors.size());
            }
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = "VALID".equals(structured.get("status")) ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }
}