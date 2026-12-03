package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultNodeDispatcherPolicyIntakeTest {

    @Test
    void nodeArgsProvideTheJobDescriptorWhenRoutedInputIsNotOne() {
        Map<String, Object> args = Map.of(
                "job_id", "all-tools-001",
                "workflow_type", "GREENFIELD",
                "target_repo", "generated",
                "target_branch", "main",
                "build_tool", "MAVEN",
                "target_java_version", 21,
                "runtime_stack", "SPRING_BOOT",
                "architecture_template_id", "spring-boot-standard",
                "service_spec_ref", "inline-spec",
                "spec", "All-nodes smoke specification");
        WorkflowDefinition.Node node = new WorkflowDefinition.Node(
                "n_policy_intake", "node_policy_intake_validator",
                new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(
                        "Policy Intake", "", false, "human", 3, "", List.of(), "all", null,
                        List.of(), "", "", null, "", "", args, true, null, List.of(), false, List.of()));

        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null);
        WorkflowContext ctx = new WorkflowContext();
        NodeResult result = dispatcher.handlePolicyIntakeValidator(
                node, null, ctx, "{\"status\":\"OK\"}");

        assertEquals("VALID", result.structured().get("outcome"));
        @SuppressWarnings("unchecked")
        Map<String, Object> descriptor = (Map<String, Object>) result.structured().get("validated_job_descriptor");
        assertEquals("all-tools-001", descriptor.get("job_id"));
        assertEquals("All-nodes smoke specification", descriptor.get("spec"));
        assertTrue(((List<?>) result.structured().get("missing_fields")).isEmpty());
    }
}
