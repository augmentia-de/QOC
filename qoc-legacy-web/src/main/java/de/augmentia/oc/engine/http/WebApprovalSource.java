package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.PendingApprovalSql;
import de.augmentia.oc.engine.core.model.ApprovalResult;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.ApprovalSource;
import de.augmentia.oc.engine.core.port.store.PendingApprovalStore;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Human-in-the-loop approval source for the web UI. The waiting future is
 * process-local, but the request itself is persisted so it is visible after a
 * restart and can be reconciled/expired by operators.
 */
@ApplicationScoped
public class WebApprovalSource implements ApprovalSource {

    private static final String PENDING = "PENDING";
    private static final String ORPHANED = "ORPHANED";
    private static final String DECIDED = "DECIDED";
    private static final String EXPIRED = "EXPIRED";

    private final Map<String, CompletableFuture<ApprovalResult>> pending =
            new ConcurrentHashMap<>();
    /** Requests opened through the non-blocking path. */
    private final Map<String, PendingApprovalStore.PendingApproval> asyncPending =
            new ConcurrentHashMap<>();
    /** Decisions waiting to be consumed by a resumed run. */
    private final Map<String, ApprovalResult> asyncDecisions =
            new ConcurrentHashMap<>();

    @Inject
    Instance<DataSource> dataSource;

    @Inject
    @ConfigProperty(name = "engine.storage", defaultValue = "")
    String storageKind;

    @Inject
    @ConfigProperty(name = "engine.approval.interactive-timeout-seconds", defaultValue = "300")
    long timeoutSeconds;

    private DataSource dataSourceOrNull() {
        if ("memory".equalsIgnoreCase(storageKind)) return null;
        return dataSource.isResolvable() ? dataSource.get() : null;
    }

    /**
     * Non-blocking approval request. The prompt worker returns
     * {@link ApprovalResult.Paused} immediately; the decision is stored here
     * (and, when available, in the database) and consumed after resume.
     */
    /** Removes all in-memory and durable approval rows for a deleted session. */
    public void deleteBySession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        pending.keySet().removeIf(key -> key.startsWith(sessionId + ":"));
        asyncPending.keySet().removeIf(key -> key.startsWith(sessionId + ":"));
        asyncDecisions.keySet().removeIf(key -> key.startsWith(sessionId + ":"));
        DataSource ds = dataSourceOrNull();
        if (ds != null) {
            try { PendingApprovalSql.deleteBySession(ds, sessionId); }
            catch (Exception e) { java.util.logging.Logger.getLogger(WebApprovalSource.class.getName())
                    .warning("delete approvals failed for " + sessionId + ": " + e.getMessage()); }
        }
    }

    @Override
    public ApprovalResult requestAsync(PermissionRequestId requestId, SessionId sessionId,
                                       String action, String context, String approvalUrl) {
        String key = key(sessionId.value(), requestId.value());
        ApprovalResult decided = asyncDecisions.remove(key);
        if (decided != null) return decided;
        if (asyncPending.containsKey(key)) {
            return new ApprovalResult.Paused(requestId.value(), approvalUrl == null ? "" : approvalUrl);
        }
        ApprovalResult persisted = persistedResult(requestId.value());
        if (persisted != null) return persisted;

        Instant now = Instant.now();
        Instant deadline = now.plusSeconds(Math.max(1, timeoutSeconds));
        if (dataSourceOrNull() != null) {
            try {
                persistPending(requestId.value(), sessionId.value(), action, context, now, deadline);
            } catch (Exception e) {
                return new ApprovalResult.Denied(Option.some("approval store unavailable"));
            }
        }
        asyncPending.put(key, new PendingApprovalStore.PendingApproval(
                requestId.value(), sessionId.value(), action, context, now, deadline, PENDING));
        startExpiry(key, requestId.value(), deadline);
        return new ApprovalResult.Paused(requestId.value(), approvalUrl == null ? "" : approvalUrl);
    }

    private void startExpiry(String key, String requestId, Instant deadline) {
        long delayMillis = Math.max(1, deadline.toEpochMilli() - System.currentTimeMillis());
        Thread.ofVirtual().name("approval-expiry-" + requestId).start(() -> {
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                return;
            }
            if (asyncPending.remove(key) != null) {
                markExpired(requestId);
                asyncDecisions.put(key, new ApprovalResult.Denied(
                        Option.some("approval timed out")));
            }
        });
    }

    private ApprovalResult persistedResult(String requestId) {
        DataSource ds = dataSourceOrNull();
        if (ds == null) return null;
        try {
            String decision = PendingApprovalSql.decision(ds, requestId);
            if (decision == null || decision.isBlank()) return null;
            if ("approved".equalsIgnoreCase(decision) || "approve".equalsIgnoreCase(decision)) {
                return new ApprovalResult.Approved();
            }
            String feedback = PendingApprovalSql.feedback(ds, requestId);
            return new ApprovalResult.Denied(Option.some(
                    feedback == null || feedback.isBlank() ? "denied" : feedback));
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public ApprovalResult request(PermissionRequestId requestId, SessionId sessionId,
                                  String action, String context) {
        String key = key(sessionId.value(), requestId.value());
        ApprovalResult decided = asyncDecisions.remove(key);
        if (decided != null) return decided;
        Instant now = Instant.now();
        Instant deadline = now.plusSeconds(Math.max(1, timeoutSeconds));
        if (dataSourceOrNull() != null) {
            try {
                persistPending(requestId.value(), sessionId.value(), action, context, now, deadline);
            } catch (Exception e) {
                // Fail closed: an approval that cannot be made durable must not be
                // silently approved or left in a process-local limbo.
                return new ApprovalResult.Denied(Option.some("approval store unavailable"));
            }
        }

        CompletableFuture<ApprovalResult> future = new CompletableFuture<>();
        pending.put(key, future);
        try {
            return future.get(Math.max(1, timeoutSeconds), TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            markExpired(requestId.value());
            return new ApprovalResult.Denied(Option.some("approval timed out"));
        } catch (Exception e) {
            markExpired(requestId.value());
            return new ApprovalResult.Denied(Option.some("approval failed: " + e.getMessage()));
        } finally {
            pending.remove(key);
        }
    }

    /** Resolves a pending request. Returns true if it was pending or persisted. */
    public boolean resolve(String sessionId, String requestId, ApprovalResult result) {
        String key = key(sessionId, requestId);
        CompletableFuture<ApprovalResult> future = pending.remove(key);
        boolean completed = future != null && future.complete(result);
        boolean async = asyncPending.remove(key) != null;
        if (async) asyncDecisions.put(key, result);
        boolean persisted = markDecided(requestId);
        return completed || async || persisted;
    }

    public boolean hasPending(String sessionId, String requestId) {
        String key = key(sessionId, requestId);
        return pending.containsKey(key) || asyncPending.containsKey(key);
    }

    /** Pending rows, including orphaned rows and in-memory async requests. */
    public List<PendingApprovalStore.PendingApproval> pending(String sessionId) {
        List<PendingApprovalStore.PendingApproval> result = new ArrayList<>();
        for (PendingApprovalStore.PendingApproval approval : asyncPending.values()) {
            if (sessionId == null || sessionId.equals(approval.sessionId())) {
                result.add(approval);
            }
        }
        DataSource ds = dataSourceOrNull();
        if (ds == null) return List.copyOf(result);
        try {
            for (PendingApprovalStore.PendingApproval approval
                    : PendingApprovalSql.pending(ds, sessionId)) {
                boolean present = result.stream().anyMatch(p -> p.id().equals(approval.id()));
                if (!present) result.add(approval);
            }
        } catch (Exception e) {
            // Keep the in-memory view; a durable read failure must not hide it.
        }
        return List.copyOf(result);
    }

    private void persistPending(String requestId, String sessionId, String action,
                                String context, Instant createdAt, Instant deadline)
            throws Exception {
        DataSource ds = dataSourceOrNull();
        if (ds == null) return;
        PendingApprovalSql.persistPending(ds, requestId, sessionId, action, context,
                createdAt, deadline, null, null);
    }

    private boolean markDecided(String requestId) {
        return updateState(requestId, DECIDED);
    }

    private void markExpired(String requestId) {
        updateState(requestId, EXPIRED);
    }

    /** Deletes decided approvals older than the cutoff. */
    public int deleteDecidedBefore(Instant cutoff) {
        DataSource ds = dataSourceOrNull();
        if (ds == null) return 0;
        try {
            return PendingApprovalSql.deleteDecidedBefore(ds, cutoff);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Marks approvals from a previous process as orphaned, not silently lost. */
    public int recoverOrphans() {
        DataSource ds = dataSourceOrNull();
        if (ds == null) return 0;
        try {
            return PendingApprovalSql.recoverOrphans(ds);
        } catch (Exception e) {
            return 0;
        }
    }

    private boolean updateState(String requestId, String state) {
        DataSource ds = dataSourceOrNull();
        if (ds == null) return false;
        try {
            PendingApprovalSql.markState(ds, requestId, state);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String key(String sessionId, String requestId) {
        return sessionId + ":" + requestId;
    }

}
