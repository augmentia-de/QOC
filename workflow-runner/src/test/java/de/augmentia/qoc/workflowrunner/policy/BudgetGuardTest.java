package de.augmentia.qoc.workflowrunner.policy;

import de.augmentia.qoc.workflowrunner.runner.WorkflowRunSnapshot;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BudgetGuardTest {

    private WorkflowRunSnapshot snapshot(int completed, long tokens, double cost, long tools, long subagents, Instant start) {
        return new WorkflowRunSnapshot("run1", "s1", "", "wf", "wf run", "1.0", "hash", "in",
                "RUNNING", "n1", "n1", "", Map.of(), Map.of(),
                Map.of("tokens_used", tokens, "cost_usd_used", cost,
                        "tool_calls_used", tools, "subagent_invocations_used", subagents),
                java.util.stream.IntStream.range(0, completed).mapToObj(i -> "n" + i).toList(),
                0, null, true, true, start, start);
    }

    @Test
    void continueWhenWithinBudget() {
        Instant start = Instant.now();
        WorkflowRunSnapshot snap = snapshot(2, 1000, 1.0, 5, 1, start);
        assertEquals(BudgetGuard.Decision.CONTINUE,
                BudgetGuard.check(snap, ExecutionPolicy.defaults(), start));
    }

    @Test
    void abortWhenIterationsExceeded() {
        Instant start = Instant.now();
        WorkflowRunSnapshot snap = snapshot(100, 0, 0, 0, 0, start);
        assertEquals(BudgetGuard.Decision.ABORT_BUDGET,
                BudgetGuard.check(snap, ExecutionPolicy.defaults(), start));
    }

    @Test
    void abortWhenTokensExceeded() {
        Instant start = Instant.now();
        WorkflowRunSnapshot snap = snapshot(1, 1_000_000, 0, 0, 0, start);
        assertEquals(BudgetGuard.Decision.ABORT_BUDGET,
                BudgetGuard.check(snap, ExecutionPolicy.defaults(), start));
    }

    @Test
    void abortWhenWallClockExceeded() {
        Instant start = Instant.now().minusSeconds(10000);
        WorkflowRunSnapshot snap = snapshot(1, 0, 0, 0, 0, start);
        assertEquals(BudgetGuard.Decision.ABORT_BUDGET,
                BudgetGuard.check(snap, ExecutionPolicy.defaults(), Instant.now()));
    }

    @Test
    void nullSnapshotContinues() {
        assertEquals(BudgetGuard.Decision.CONTINUE,
                BudgetGuard.check(null, ExecutionPolicy.defaults()));
    }
}