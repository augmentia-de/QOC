package de.augmentia.qoc.workflowrunner.policy;

import de.augmentia.qoc.workflowrunner.runner.WorkflowRunSnapshot;

import java.time.Instant;
import java.util.Map;

/**
 * Deterministic guard against runaway loops and cost explosion.
 *
 * <p>Returns {@link Decision#CONTINUE} or {@link Decision#ABORT_BUDGET} based on
 * the current run snapshot and the central {@link ExecutionPolicy}.</p>
 */
public final class BudgetGuard {

    public enum Decision { CONTINUE, ABORT_BUDGET }

    private BudgetGuard() {}

    public static Decision check(WorkflowRunSnapshot snapshot, ExecutionPolicy policy, Instant now) {
        if (snapshot == null || policy == null) return Decision.CONTINUE;

        long iterations = snapshot.completedNodes() == null ? 0 : snapshot.completedNodes().size();
        long elapsed = 0;
        if (snapshot.startedAt() != null && now != null) {
            elapsed = java.time.Duration.between(snapshot.startedAt(), now).getSeconds();
        }
        return check(iterations, elapsed, snapshot.workflowState(), policy);
    }

    /**
     * Compares already-measured usage against the policy limits.
     *
     * <p>Used by the live run loop, which tracks its counters itself and must
     * not materialise a snapshot on every step. Both this overload and
     * {@link #check(WorkflowRunSnapshot, ExecutionPolicy, Instant)} share the
     * same limit logic.</p>
     *
     * @param iterations    completed workflow iterations (nodes)
     * @param elapsedSeconds wall-clock seconds since the run started
     * @param usage         counters keyed {@code tokens_used},
     *                      {@code cost_usd_used}, {@code tool_calls_used},
     *                      {@code subagent_invocations_used}; may be {@code null}
     * @param policy        the policy; {@code null} continues
     * @return the decision
     */
    public static Decision check(long iterations, long elapsedSeconds,
                                 Map<String, Object> usage, ExecutionPolicy policy) {
        if (policy == null) return Decision.CONTINUE;
        ExecutionPolicy.GlobalLimits gl = policy.globalLimits();

        if (iterations >= gl.maxTotalWorkflowIterations()) {
            return Decision.ABORT_BUDGET;
        }
        if (elapsedSeconds > gl.maxWallClockSeconds()) {
            return Decision.ABORT_BUDGET;
        }

        // Token/cost/tool/subagent budgets are tracked in workflowState if present.
        if (usage != null) {
            long tokens = longVal(usage, "tokens_used");
            if (tokens > gl.maxTotalTokensPerRun()) return Decision.ABORT_BUDGET;
            double cost = doubleVal(usage, "cost_usd_used");
            if (cost > gl.maxTotalCostUsdPerRun()) return Decision.ABORT_BUDGET;
            long toolCalls = longVal(usage, "tool_calls_used");
            if (toolCalls > gl.maxToolCallsPerRun()) return Decision.ABORT_BUDGET;
            long subagents = longVal(usage, "subagent_invocations_used");
            if (subagents > gl.maxSubagentInvocationsPerRun()) return Decision.ABORT_BUDGET;
        }

        return Decision.CONTINUE;
    }

    public static Decision check(WorkflowRunSnapshot snapshot, ExecutionPolicy policy) {
        return check(snapshot, policy, Instant.now());
    }

    private static long longVal(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.longValue();
        if (v instanceof String s) {
            try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
        }
        return 0;
    }

    private static double doubleVal(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {}
        }
        return 0;
    }
}