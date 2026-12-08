package de.augmentia.qoc.team.workflow;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Descriptors of the team nodes. Only public through {@link TeamNodeFactory}. */
final class TeamNodeDescriptors {

    static final String TEAM_APPLY = "team_apply";
    static final String TEAM_DISCUSS = "team_discuss";
    static final String TEAM_DELEGATE = "team_delegate";
    static final String TEAM_HIRE = "team_hire";

    private TeamNodeDescriptors() {
    }

    static Set<String> ids() {
        return Set.of(TEAM_APPLY, TEAM_DISCUSS, TEAM_DELEGATE, TEAM_HIRE);
    }

    static NodeRegistry registry() {
        NodeRegistry registry = NodeRegistry.empty();
        registry.register(apply(), false);
        registry.register(discuss(), false);
        registry.register(delegate(), false);
        registry.register(hire(), false);
        return registry;
    }

    private static NodeDescriptor apply() {
        return new NodeDescriptor(
                TEAM_APPLY, "team", "Apply team bundle",
                "Creates a validated team bundle and returns its team id.",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "AWAITING_APPROVAL", "POLICY_REJECTED"),
                "team_apply", Map.of(), List.of(), 1, true, false);
    }

    private static NodeDescriptor discuss() {
        return new NodeDescriptor(
                TEAM_DISCUSS, "team", "Team discussion",
                "Runs a bounded team discussion and returns the lead's summary.",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "BUDGET_EXCEEDED", "AWAITING_INPUT"),
                "team_discuss", Map.of(), List.of(), 1, true, false);
    }

    private static NodeDescriptor delegate() {
        return new NodeDescriptor(
                TEAM_DELEGATE, "team", "Team delegation",
                "The lead hands tasks to specialists and answers once with every result.",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "BUDGET_EXCEEDED", "RETRYABLE_FAILURE"),
                "team_delegate", Map.of(), List.of(), 1, true, false);
    }

    private static NodeDescriptor hire() {
        return new NodeDescriptor(
                TEAM_HIRE, "team", "Propose a hire",
                "Proposes a new agent; the person decides (or the policy does).",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "AWAITING_APPROVAL", "POLICY_REJECTED"),
                "team_hire", Map.of(), List.of(), 1, true, false);
    }
}
