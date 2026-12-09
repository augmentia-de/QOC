package de.augmentia.qoc.team.api;

import java.time.Instant;
import java.util.List;

/** Journal row of one provisioning attempt. */
public record TeamCreation(
        CreationId id,
        TeamId teamId,
        String requestSha256,
        TeamResult result,
        String status,          // pending | applied | undone | failed
        Instant createdAt,
        Instant undoUntil
) {
    public TeamCreation {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        if (teamId == null) throw new IllegalArgumentException("teamId must not be null");
        if (requestSha256 == null) requestSha256 = "";
        if (status == null || status.isBlank()) status = "pending";
        if (!List.of("pending", "applied", "undone", "failed").contains(status)) {
            throw new IllegalArgumentException("unknown creation status: " + status);
        }
        if (createdAt == null) createdAt = Instant.EPOCH;
        if (undoUntil == null) undoUntil = createdAt;
    }
}
