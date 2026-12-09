package de.augmentia.qoc.team.domain;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.TeamId;

import java.time.Instant;
import java.util.Set;

/** One task a lead handed to a specialist, with its child session and usage. */
public record TeamDelegation(
        String id,
        TeamId teamId,
        AgentId leadAgentId,
        AgentId specialistAgentId,
        SessionId parentSessionId,
        SessionId childSessionId,
        String task,
        String status,
        String resultText,
        long inputTokens,
        long outputTokens,
        String errorCode,
        Instant createdAt,
        Instant updatedAt
) {
    public static final Set<String> STATUSES =
            Set.of("queued", "running", "done", "failed", "cancelled");

    public TeamDelegation {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (teamId == null) throw new IllegalArgumentException("teamId must not be null");
        if (leadAgentId == null) throw new IllegalArgumentException("leadAgentId must not be null");
        if (specialistAgentId == null) throw new IllegalArgumentException("specialistAgentId must not be null");
        if (task == null) task = "";
        if (status == null || status.isBlank()) status = "queued";
        if (!STATUSES.contains(status)) throw new IllegalArgumentException("unknown delegation status: " + status);
        if (resultText == null) resultText = "";
        if (inputTokens < 0) inputTokens = 0;
        if (outputTokens < 0) outputTokens = 0;
        if (errorCode == null) errorCode = "";
        if (createdAt == null) createdAt = Instant.EPOCH;
        if (updatedAt == null) updatedAt = createdAt;
    }
}
