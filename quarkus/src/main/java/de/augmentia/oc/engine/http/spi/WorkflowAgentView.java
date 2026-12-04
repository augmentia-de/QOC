package de.augmentia.oc.engine.http.spi;

import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy;

import java.util.List;
import java.util.Map;

/**
 * Neutral view of a workflow-managed agent. The core HTTP layer uses this
 * record so it never imports the workflow runner. The full app maps the
 * workflow agent store into this shape.
 */
public record WorkflowAgentView(
        String id,
        String name,
        String version,
        String category,
        String model,
        double temperature,
        int maxTokens,
        double topP,
        List<String> tools,
        List<String> guardrailsInput,
        List<String> guardrailsOutput,
        List<String> hooks,
        boolean jsonOutput,
        boolean active,
        String systemPrompt,
        Map<String, Object> responseSchema,
        String ownerId,
        List<String> rolesAllowed,
        String mode,
        AgentSkillPolicy skills,
        int maxTurns,
        double maxCost,
        boolean requiresHITL,
        List<Rule> permissions,
        String dataPolicyRules
) {
    public WorkflowAgentView {
        if (id == null) id = "";
        if (name == null) name = "";
        if (version == null) version = "1.0.0";
        if (category == null) category = "";
        if (model == null) model = "";
        if (tools == null) tools = List.of();
        else tools = List.copyOf(tools);
        if (guardrailsInput == null) guardrailsInput = List.of();
        else guardrailsInput = List.copyOf(guardrailsInput);
        if (guardrailsOutput == null) guardrailsOutput = List.of();
        else guardrailsOutput = List.copyOf(guardrailsOutput);
        if (hooks == null) hooks = List.of();
        else hooks = List.copyOf(hooks);
        if (systemPrompt == null) systemPrompt = "";
        if (responseSchema == null) responseSchema = Map.of();
        if (ownerId == null) ownerId = "";
        if (rolesAllowed == null) rolesAllowed = List.of();
        else rolesAllowed = List.copyOf(rolesAllowed);
        if (mode == null || mode.isBlank()) mode = "all";
        if (dataPolicyRules == null) dataPolicyRules = "";
        if (permissions == null) permissions = List.of();
        else permissions = List.copyOf(permissions);
    }
}
