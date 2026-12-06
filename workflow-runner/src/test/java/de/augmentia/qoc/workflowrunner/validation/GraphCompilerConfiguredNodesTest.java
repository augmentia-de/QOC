package de.augmentia.qoc.workflowrunner.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GraphCompilerConfiguredNodesTest {

    private static NodeTypeCatalog catalog() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        NodeRegistry registry = NodeRegistry.empty();
        registry.register(new NodeDescriptor(
                "node_rest_preset", "deterministic", "REST Preset", "",
                mapper.readTree("""
                        {"type":"object","properties":{"url":{"type":"string"}},"required":["url"]}
                        """),
                null, null, List.of(), "rest_call",
                Map.of("args", Map.of("method", "POST")),
                List.of("rest_preset_alias"), 1, true, false), false);
        return new NodeTypeCatalog(registry);
    }

    private static WorkflowDefinition definition(String type, Map<String, Object> args) {
        WorkflowDefinition.NodeData empty = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", Map.of(), null);
        WorkflowDefinition.NodeData preset = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, null);
        return new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(
                        new WorkflowDefinition.Node("start", "start",
                                new WorkflowDefinition.Point(0, 0), empty),
                        new WorkflowDefinition.Node("preset", type,
                                new WorkflowDefinition.Point(10, 0), preset),
                        new WorkflowDefinition.Node("end", "end",
                                new WorkflowDefinition.Point(20, 0), empty)),
                List.of(
                        new WorkflowDefinition.Edge("e1", "start", "preset", null, null),
                        new WorkflowDefinition.Edge("e2", "preset", "end", null, null)),
                List.of(), "owner", "");
    }

    @Test
    void configuredTypeAndAliasValidate() throws Exception {
        NodeTypeCatalog catalog = catalog();

        var result = GraphCompiler.validate(definition("node_rest_preset",
                Map.of("url", "https://example.test")), Set.of(), catalog);
        assertTrue(result.valid(), () -> String.join("; ", result.errors()));

        var alias = GraphCompiler.validate(definition("rest_preset_alias",
                Map.of("url", "https://example.test")), Set.of(), catalog);
        assertTrue(alias.valid(), () -> String.join("; ", alias.errors()));
    }

    @Test
    void staticArgsAreValidatedAgainstInputSchema() throws Exception {
        NodeTypeCatalog catalog = catalog();

        var result = GraphCompiler.validate(definition("node_rest_preset", Map.of()),
                Set.of(), catalog);

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("required field missing: url")),
                () -> String.join("; ", result.errors()));
    }

    @Test
    void templatePlaceholdersAreSkipped() throws Exception {
        NodeTypeCatalog catalog = catalog();

        var result = GraphCompiler.validate(definition("node_rest_preset",
                Map.of("url", "${state.url}")), Set.of(), catalog);

        assertTrue(result.valid(), () -> String.join("; ", result.errors()));
    }

    @Test
    void catalogIsPerCallAndNeverInstalledGlobally() throws Exception {
        NodeTypeCatalog catalog = catalog();

        assertTrue(GraphCompiler.validate(definition("node_rest_preset",
                Map.of("url", "https://example.test")), Set.of(), catalog).valid());

        // The same definition is invalid without the catalog. Proves that the
        // previous call did not leak the catalog into a process-global slot.
        var builtInOnly = GraphCompiler.validate(definition("node_rest_preset",
                Map.of("url", "https://example.test")), Set.of(), null);
        assertFalse(builtInOnly.valid());
        assertTrue(builtInOnly.errors().stream()
                .anyMatch(error -> error.contains("Invalid node type 'node_rest_preset'")));
    }
}
