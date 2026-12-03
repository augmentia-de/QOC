package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonValidatorNodeTest {

    private static WorkflowDefinition.Node node(Map<String, Object> args) {
        return new WorkflowDefinition.Node(
                "validate", "node_json_validator", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "Validate", "", false, "human", 1, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "",
                        args, true, null, List.of(), false, List.of()));
    }

    @Test
    void acceptsStructuredDataAndSchemaObjects() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("required", List.of("outcome"));
        schema.put("properties", Map.of(
                "outcome", Map.of("type", "string", "enum", List.of("VALID", "INVALID"))));

        Map<String, Object> data = Map.of("outcome", "VALID");
        WorkflowContext ctx = new WorkflowContext();

        NodeResult result = new JsonValidatorNode().handle(
                node(Map.of("schema", schema, "data", data)), null, ctx, "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("VALID", result.structured().get("status"));
        assertEquals("VALID", ctx.getNodeOutput("validate") instanceof Map<?, ?> map
                ? map.get("status") : null);
    }

    @Test
    void reportsStructuredDataThatViolatesTheSchema() {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "required", List.of("outcome"),
                "properties", Map.of("outcome", Map.of("type", "string")));
        Map<String, Object> data = Map.of("other", "value");
        WorkflowContext ctx = new WorkflowContext();

        NodeResult result = new JsonValidatorNode().handle(
                node(Map.of("schema", schema, "data", data)), null, ctx, "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("INVALID", result.structured().get("status"));
        assertEquals(1, result.structured().get("error_count"));
    }
}
