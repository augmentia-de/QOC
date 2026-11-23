package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.ErrorFingerprint;
import de.augmentia.qoc.workflowrunner.policy.BudgetGuard;
import de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy;

import java.time.Instant;
import java.util.Map;

/**
 * Enforces the execution policy inside the workflow run loop.
 *
 * <p>Two independent guards run before every node:</p>
 * <ol>
 *   <li>{@link BudgetGuard} over the live counters in the workflow state
 *       (iterations, wall clock, tokens, cost, tool calls, subagents);</li>
 *   <li>the error-fingerprint check from {@code retry_and_backoff}: when the
 *       same failure signature occurs
 *       {@code abort_on_identical_error_fingerprint_count} times in a row, the
 *       run is not retried any further.</li>
 * </ol>
 *
 * <p>The class is intentionally stateful but non-durable: its counters are
 * rebuildable from the workflow context, and the workflow state (which the
 * journal persists) remains the source of truth.</p>
 */
public final class WorkflowPolicyGate {

    /** Verdict of one gate evaluation. */
    public enum Verdict {
        /** Within budget, no repeated failure. */
        CONTINUE,
        /** A budget (iterations, wall clock, tokens, cost, tool calls, subagents) was exceeded. */
        ABORT_BUDGET,
        /** The same error fingerprint repeated; stop retrying and ask a human. */
        ABORT_REPEATED_FAILURE
    }

    /** Workflow-state key holding the last error fingerprint. */
    public static final String STATE_LAST_FINGERPRINT = "lastErrorFingerprint";
    /** Workflow-state key holding the number of consecutive identical fingerprints. */
    public static final String STATE_REPEAT_COUNT = "lastErrorFingerprintRepeats";

    private final ExecutionPolicy policy;
    private final Instant now;

    public WorkflowPolicyGate(ExecutionPolicy policy) {
        this(policy, null);
    }

    public WorkflowPolicyGate(ExecutionPolicy policy, Instant now) {
        this.policy = policy == null ? ExecutionPolicy.defaults() : policy;
        this.now = now;
    }

    public ExecutionPolicy policy() {
        return policy;
    }

    /**
     * Evaluates the budget against a live context.
     *
     * <p>{@link WorkflowContext} does not expose a run start time, so the wall
     * clock is measured from {@code state.startedAtMillis} when a caller set
     * it; otherwise only the counter budgets apply.</p>
     *
     * @param ctx the running workflow context
     * @return the verdict; {@link Verdict#CONTINUE} when nothing is violated
     */
    public Verdict checkBudget(WorkflowContext ctx) {
        if (ctx == null) return Verdict.CONTINUE;
        Map<String, Object> state = ctx.getWorkflowState();
        long iterations = countExecutions(state.get("_nodeExecutionCounts"));
        long elapsed = elapsedSeconds(state);
        BudgetGuard.Decision decision = BudgetGuard.check(iterations, elapsed, state, policy);
        return decision == BudgetGuard.Decision.ABORT_BUDGET
                ? Verdict.ABORT_BUDGET
                : Verdict.CONTINUE;
    }

    /**
     * Records a failure fingerprint and reports whether the run must stop
     * retrying. The counters live in the workflow state so they survive a
     * resume.
     *
     * @param ctx  the running workflow context
     * @param node the node that failed
     * @param code the error code, or {@code null} when unknown
     * @param message the raw failure message
     * @return {@link Verdict#ABORT_REPEATED_FAILURE} when the configured
     *         repeat count is reached, otherwise {@link Verdict#CONTINUE}
     */
    public Verdict recordFailure(WorkflowContext ctx, String node, String code, String message) {
        if (ctx == null) return Verdict.CONTINUE;
        ExecutionPolicy.RetryAndBackoff retry = policy.retryAndBackoff();
        int limit = Math.max(2, retry.abortOnIdenticalErrorFingerprintCount());
        String key = fingerprintKey(node, code, message);
        Object previous = ctx.getState(STATE_LAST_FINGERPRINT);
        int repeats = 1;
        if (previous instanceof String previousKey && previousKey.equals(key)) {
            Object stored = ctx.getState(STATE_REPEAT_COUNT);
            repeats = toInt(stored) + 1;
        }
        ctx.setState(STATE_LAST_FINGERPRINT, key);
        ctx.setState(STATE_REPEAT_COUNT, repeats);
        return repeats >= limit ? Verdict.ABORT_REPEATED_FAILURE : Verdict.CONTINUE;
    }

    /**
     * Clears the repeat counter after a successful node, so only consecutive
     * identical failures count.
     */
    public void recordSuccess(WorkflowContext ctx) {
        if (ctx == null) return;
        ctx.setState(STATE_LAST_FINGERPRINT, "");
        ctx.setState(STATE_REPEAT_COUNT, 0L);
    }

    /**
     * Builds the comparable key of a failure. Uses
     * {@link ErrorFingerprint#normalize(String)} so differing line numbers do not
     * hide a repeated failure.
     */
    public static String fingerprintKey(String node, String code, String message) {
        String normalizedCode = code == null ? "" : code.trim();
        de.augmentia.qoc.workflowrunner.model.ErrorCode errorCode =
                de.augmentia.qoc.workflowrunner.model.ErrorCode.fromString(normalizedCode);
        ErrorFingerprint fingerprint = new ErrorFingerprint(node, errorCode, message);
        // Keep the raw code when it is not part of the catalogue, so an unknown
        // but repeated code still trips the guard.
        return errorCode == null && !normalizedCode.isEmpty()
                ? fingerprint.key() + "|" + normalizedCode
                : fingerprint.key();
    }

    private static Instant startInstant(Map<String, Object> state) {
        Object value = state.get("startedAtMillis");
        if (value instanceof Number n && n.longValue() > 0) {
            return Instant.ofEpochMilli(n.longValue());
        }
        return Instant.EPOCH;
    }

    /**
     * Wall-clock seconds since the run started.
     *
     * <p>Without a recorded start time the wall clock is not measurable, so the
     * guard reports {@code 0} and leaves the decision to the counters. That is
     * deliberate: guessing a start time would abort healthy runs.</p>
     */
    private long elapsedSeconds(Map<String, Object> state) {
        Instant start = startInstant(state);
        if (start.equals(Instant.EPOCH)) return 0;
        return java.time.Duration.between(start, now == null ? Instant.now() : now).getSeconds();
    }

    private static long countExecutions(Object counts) {
        if (!(counts instanceof Map<?, ?> map)) return 0;
        long total = 0;
        for (Object value : map.values()) {
            if (value instanceof Number n) total += n.longValue();
        }
        return total;
    }

    private static int toInt(Object value) {
        if (value instanceof Number n) return n.intValue();
        if (value instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) { }
        }
        return 0;
    }
}
