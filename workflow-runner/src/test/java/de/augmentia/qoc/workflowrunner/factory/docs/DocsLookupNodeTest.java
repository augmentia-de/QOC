package de.augmentia.qoc.workflowrunner.factory.docs;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DocsLookupNodeTest {

    @Test
    void missingProjectDirReturnsEnvironment() {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData("Docs", "docs_lookup", false, "human", 3, "",
                List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null);
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("n1", "docs_lookup",
                new WorkflowDefinition.Point(0, 0), data);
        WorkflowDefinition def = new WorkflowDefinition("wf", "W", "1.0.0", "draft",
                List.of(node), List.of(), List.of(), "", "");
        WorkflowContext ctx = new WorkflowContext();

        NodeResult result = new DocsLookupNode().handle(node, def, ctx, "{\"query\":\"test\",\"ecosystem\":\"maven\"}");
        assertEquals("ENVIRONMENT", result.text());
        Map<String, Object> out = (Map<String, Object>) result.structured();
        assertEquals("ENVIRONMENT", out.get("status"));
        assertTrue(String.valueOf(out.get("rationale")).contains("No version found"));
    }

    @Test
    void withProjectDirReadsVersion() {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData("Docs", "docs_lookup", false, "human", 3, "",
                List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null);
        WorkflowDefinition.Node node = new WorkflowDefinition.Node("n1", "docs_lookup",
                new WorkflowDefinition.Point(0, 0), data);
        WorkflowDefinition def = new WorkflowDefinition("wf", "W", "1.0.0", "draft",
                List.of(node), List.of(), List.of(), "", "");
        WorkflowContext ctx = new WorkflowContext();

        String input = "{\"project_dir\":\"/home/torsten/dev/my-projects/2oc/qoc\", \"query\":\"validation\", \"ecosystem\":\"maven\"}";
        NodeResult result = new DocsLookupNode().handle(node, def, ctx, input);
        Map<String, Object> out = (Map<String, Object>) result.structured();
        String version = String.valueOf(out.get("requested_version"));
        assertFalse(version.isBlank(), "Should read version from pom.xml");
        assertNotNull(out.get("status"));
    }
}
