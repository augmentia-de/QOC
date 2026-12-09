package de.augmentia.qoc.team.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Chat-facing view of one hire proposal.
 *
 * <p>Pending proposals are the inbox of a team owner; decided ones carry the
 * decision metadata. The view never contains execution rights, only the
 * proposal content that was persisted.</p>
 */
public record HireView(
        String hireId,
        String teamId,
        String name,
        String role,
        String instructions,
        String model,
        List<String> tools,
        Map<String, Object> evidence,
        String status,
        String proposedBy,
        String createdAgentId,
        Instant createdAt,
        Instant decidedAt,
        String decidedBy
) {
    public HireView {
        if (hireId == null || hireId.isBlank()) throw new IllegalArgumentException("hireId must not be blank");
        if (teamId == null || teamId.isBlank()) throw new IllegalArgumentException("teamId must not be blank");
        if (name == null) name = "";
        if (role == null) role = "";
        if (instructions == null) instructions = "";
        if (model == null || model.isBlank()) model = "auto";
        tools = tools == null ? List.of() : List.copyOf(tools);
        evidence = evidence == null ? Map.of() : Map.copyOf(evidence);
        if (status == null || status.isBlank()) status = "pending";
        if (proposedBy == null) proposedBy = "";
        if (createdAgentId == null) createdAgentId = "";
        if (createdAt == null) createdAt = Instant.EPOCH;
        if (decidedBy == null) decidedBy = "";
    }
}
