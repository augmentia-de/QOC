package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GraphConditionValidationTest {

    private WorkflowDefinition.Node node(String id, String type) {
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData("t", "", false, "human", 3, "", List.of(), "all",
                        null, List.of(), "", "", null, "", "", Map.of(), null, null, List.of(), false));
    }

    private WorkflowDefinition defWithCondition(String cond) {
        return new WorkflowDefinition("w", "w", "1.0.0", "draft",
                List.of(node("start", "start"), node("a", "mcp_call"), node("end", "end")),
                List.of(
                        new WorkflowDefinition.Edge("e1", "start", "a", "default", null, null, null),
                        new WorkflowDefinition.Edge("e2", "a", "end", "default", cond, null, null)
                ),
                List.of(),
                "");
    }

    @Test
    void validConditionPasses() {
        WorkflowDefinition def = defWithCondition("a.output.outcome == 'PATCH_READY'");
        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of("ag"));
        assertTrue(r.valid(), r.errors().toString());
    }

    @Test
    void booleanCombinationValid() {
        WorkflowDefinition def = defWithCondition("a.output.outcome == 'PATCH_READY' && status == 'OK'");
        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of("ag"));
        assertTrue(r.valid(), r.errors().toString());
    }

    @Test
    void invalidSyntaxIsRejected() {
        WorkflowDefinition def = defWithCondition("state.x == 'y' &&");
        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of("ag"));
        assertFalse(r.valid());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("invalid condition syntax")));
    }

    @Test
    void unknownNodeInConditionIsRejected() {
        WorkflowDefinition def = defWithCondition("ghost.output.status == 'PASS'");
        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of("ag"));
        assertFalse(r.valid());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("unknown node")));
    }
}
