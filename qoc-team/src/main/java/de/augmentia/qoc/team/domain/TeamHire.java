package de.augmentia.qoc.team.domain;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.TeamId;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Persisted hire proposal and its decision. */
public record TeamHire(
        HireId id,
        TeamId teamId,
        String proposedBy,
        String name,
        String role,
        String instructions,
        String model,
        List<String> tools,
        Map<String, Object> evidence,
        String status,
        AgentId createdAgentId,
        Instant createdAt,
        Instant decidedAt,
        String decidedBy
) {
    public static final Set<String> STATUSES =
            Set.of("pending", "accepted", "denied", "auto_accepted", "undone");

    public TeamHire {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        if (teamId == null) throw new IllegalArgumentException("teamId must not be null");
        if (proposedBy == null) proposedBy = "";
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (role == null) role = "";
        if (instructions == null) instructions = "";
        if (model == null || model.isBlank()) model = "auto";
        tools = tools == null ? List.of() : List.copyOf(tools);
        evidence = evidence == null ? Map.of() : Map.copyOf(evidence);
        if (status == null || status.isBlank()) status = "pending";
        if (!STATUSES.contains(status)) throw new IllegalArgumentException("unknown hire status: " + status);
        if (createdAt == null) createdAt = Instant.EPOCH;
    }
}
