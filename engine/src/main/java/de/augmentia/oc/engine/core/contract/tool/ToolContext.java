package de.augmentia.oc.engine.core.contract.tool;
import de.augmentia.oc.engine.core.model.*;
import de.augmentia.oc.engine.core.port.world.ToolTokenService;

import java.util.List;

/**
 * Per-tool-call context. The idempotency key is stable for the announced call
 * and must be reused by approvals and recovery.
 *
 * <p>{@code permissions} are the effective rules of the current execution
 * (defaults + agent + session). Tools that need per-agent decisions, such as
 * {@code skill}, evaluate these rules instead of resolving an agent from a
 * global registry.</p>
 */
public record ToolContext(SessionId sessionId, AgentId agentId, MessageId messageId,
                          CallId callId, IdempotencyKey idempotencyKey,
                          Principal principal, ToolTokenService toolTokenService,
                          List<Rule> permissions, MemoryScope memoryScope) {

    public ToolContext {
        if (sessionId == null || agentId == null || messageId == null || callId == null) {
            throw new IllegalArgumentException("tool context ids must not be null");
        }
        if (idempotencyKey == null) {
            idempotencyKey = IdempotencyKey.of(sessionId, callId);
        }
        if (principal == null) {
            principal = Principal.anonymous();
        }
        if (toolTokenService == null) {
            toolTokenService = ToolTokenService.disabled();
        }
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        if (memoryScope == null) memoryScope = MemoryScope.global();
    }

    /** Backwards-compatible constructor using the global memory scope. */
    public ToolContext(SessionId sessionId, AgentId agentId, MessageId messageId, CallId callId,
                       IdempotencyKey idempotencyKey, Principal principal,
                       ToolTokenService toolTokenService, List<Rule> permissions) {
        this(sessionId, agentId, messageId, callId, idempotencyKey, principal,
                toolTokenService, permissions, MemoryScope.global());
    }

    public ToolContext(SessionId sessionId, AgentId agentId, MessageId messageId, CallId callId,
                       IdempotencyKey idempotencyKey, Principal principal,
                       ToolTokenService toolTokenService) {
        this(sessionId, agentId, messageId, callId, idempotencyKey, principal,
                toolTokenService, List.of(), MemoryScope.global());
    }

    public ToolContext(SessionId sessionId, AgentId agentId, MessageId messageId, CallId callId) {
        this(sessionId, agentId, messageId, callId, null, Principal.anonymous(),
                ToolTokenService.disabled(), List.of(), MemoryScope.global());
    }

    public ToolContext(SessionId sessionId, AgentId agentId, MessageId messageId, CallId callId,
                       IdempotencyKey idempotencyKey) {
        this(sessionId, agentId, messageId, callId, idempotencyKey, Principal.anonymous(),
                ToolTokenService.disabled(), List.of(), MemoryScope.global());
    }

    public ToolContext(SessionId sessionId, AgentId agentId, MessageId messageId, CallId callId,
                       IdempotencyKey idempotencyKey, Principal principal) {
        this(sessionId, agentId, messageId, callId, idempotencyKey, principal,
                ToolTokenService.disabled(), List.of(), MemoryScope.global());
    }
}
