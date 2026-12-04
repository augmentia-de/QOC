package de.augmentia.oc.engine.core.model;

import java.time.Instant;

/**
 * Durable human task for a paused workflow HITL node.
 */
public record HumanTask(
        String id,
        String runId,
        String sessionId,
        String workflowId,
        String nodeId,
        String title,
        String assignee,
        Status status,
        Instant createdAt,
        Instant deadline,
        String decision,
        String feedback,
        String channel,
        Instant decidedAt
) {
    public enum Status {
        OPEN,
        DECIDED,
        EXPIRED,
        CANCELLED
    }

    public HumanTask {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (runId == null) runId = "";
        if (sessionId == null) sessionId = "";
        if (workflowId == null) workflowId = "";
        if (nodeId == null) nodeId = "";
        if (title == null) title = "";
        if (assignee == null || assignee.isBlank()) assignee = "human";
        if (status == null) status = Status.OPEN;
        if (createdAt == null) createdAt = Instant.EPOCH;
        if (deadline == null) deadline = Instant.EPOCH;
        if (decision == null) decision = "";
        if (feedback == null) feedback = "";
        if (channel == null) channel = "";
        if (decidedAt == null) decidedAt = Instant.EPOCH;
    }

    public boolean hasDeadline() {
        return deadline != null && !Instant.EPOCH.equals(deadline);
    }
}
