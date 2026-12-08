package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;

/**
 * Actor and correlation of one node call. No workflow definition and no team
 * knowledge: hosts pass it to handlers that need an idempotency key or the
 * caller's principal.
 */
public record NodeCallContext(
        Principal principal,
        SessionId sessionId,
        String runId,
        String nodeId,
        String idempotencyKey
) {
    public NodeCallContext {
        if (principal == null) principal = Principal.anonymous();
        if (runId == null) runId = "";
        if (nodeId == null) nodeId = "";
        if (idempotencyKey == null) idempotencyKey = "";
    }

    /**
     * Builds the context from the values the dispatcher has. {@code cacheKey}
     * is the session id in production; {@code runId} comes from the
     * {@link WorkflowExecutor}. Without a run id the journaled start time
     * distinguishes two runs of the same session.
     */
    public static NodeCallContext of(Principal principal, String cacheKey, String runId,
                                     String nodeId, WorkflowContext ctx) {
        SessionId session = parse(cacheKey);
        String run = (runId == null || runId.isBlank())
                ? "ctx:" + cacheKey + ":" + (ctx == null ? "" : ctx.getState("startedAtMillis"))
                : "run:" + runId;
        return new NodeCallContext(principal, session, runId, nodeId, run + ":" + nodeId);
    }

    private static SessionId parse(String raw) {
        try {
            return raw == null ? null : SessionId.parse(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
