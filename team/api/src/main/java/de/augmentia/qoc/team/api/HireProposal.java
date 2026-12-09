package de.augmentia.qoc.team.api;

import java.util.List;
import java.util.Map;

/**
 * Request to add one agent to a team. Tools, permissions and roles are
 * clamped by the host against the caller; a proposal never grants authority.
 */
public record HireProposal(
        String name,
        String role,
        String instructions,
        String model,
        List<String> tools,
        String reason,
        Map<String, Object> evidence
) {
    public HireProposal {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("hire name must not be blank");
        if (role == null) role = "";
        if (instructions == null) instructions = "";
        if (model == null || model.isBlank()) model = "auto";
        tools = tools == null ? List.of() : List.copyOf(tools);
        if (reason == null) reason = "";
        evidence = evidence == null ? Map.of() : Map.copyOf(evidence);
    }
}
