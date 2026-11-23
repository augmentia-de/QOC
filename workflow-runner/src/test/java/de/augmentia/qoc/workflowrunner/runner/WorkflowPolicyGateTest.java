package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowPolicyGateTest {

    private static ExecutionPolicy policy(int iterations, long wallClock, long tokens) {
        return new ExecutionPolicy(
                new ExecutionPolicy.GlobalLimits(iterations, wallClock, tokens, 15.0, 120, 18),
                java.util.Map.of(),
                ExecutionPolicy.RetryAndBackoff.defaults());
    }

    @Test
    void continuesWhenNothingIsExceeded() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(policy(8, 2400, 450000));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("_nodeExecutionCounts", java.util.Map.of("n1", 1L));
        ctx.setState("tokens_used", 100L);

        assertEquals(WorkflowPolicyGate.Verdict.CONTINUE, gate.checkBudget(ctx));
    }

    @Test
    void abortsWhenIterationBudgetIsExhausted() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(policy(3, 2400, 450000));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("_nodeExecutionCounts", java.util.Map.of("n1", 3L));

        assertEquals(WorkflowPolicyGate.Verdict.ABORT_BUDGET, gate.checkBudget(ctx));
    }

    @Test
    void abortsWhenTokenBudgetIsExhausted() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(policy(8, 2400, 1000));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("tokens_used", 2000L);

        assertEquals(WorkflowPolicyGate.Verdict.ABORT_BUDGET, gate.checkBudget(ctx));
    }

    @Test
    void abortsWhenWallClockIsExceeded() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(policy(8, 60, 450000));
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("startedAtMillis", java.time.Instant.now().minusSeconds(3600).toEpochMilli());

        assertEquals(WorkflowPolicyGate.Verdict.ABORT_BUDGET, gate.checkBudget(ctx));
    }

    @Test
    void unknownStartTimeDoesNotAbortOnWallClock() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(policy(8, 1, 450000));
        WorkflowContext ctx = new WorkflowContext();

        assertEquals(WorkflowPolicyGate.Verdict.CONTINUE, gate.checkBudget(ctx));
    }

    @Test
    void nullContextContinues() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(ExecutionPolicy.defaults());
        assertEquals(WorkflowPolicyGate.Verdict.CONTINUE, gate.checkBudget(null));
    }

    @Test
    void repeatedIdenticalFailureTripsTheGuard() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(ExecutionPolicy.defaults());
        WorkflowContext ctx = new WorkflowContext();

        assertEquals(WorkflowPolicyGate.Verdict.CONTINUE,
                gate.recordFailure(ctx, "n1", "ERR_COMPILE_API", "cannot find symbol at Foo.java:42:"));
        assertEquals(WorkflowPolicyGate.Verdict.ABORT_REPEATED_FAILURE,
                gate.recordFailure(ctx, "n1", "ERR_COMPILE_API", "cannot find symbol at Foo.java:99:"));
    }

    @Test
    void successResetsTheRepeatCounter() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(ExecutionPolicy.defaults());
        WorkflowContext ctx = new WorkflowContext();

        gate.recordFailure(ctx, "n1", "ERR_COMPILE_API", "same");
        gate.recordSuccess(ctx);

        assertEquals(WorkflowPolicyGate.Verdict.CONTINUE,
                gate.recordFailure(ctx, "n1", "ERR_COMPILE_API", "same"));
    }

    @Test
    void differentFailuresDoNotTripTheGuard() {
        WorkflowPolicyGate gate = new WorkflowPolicyGate(ExecutionPolicy.defaults());
        WorkflowContext ctx = new WorkflowContext();

        gate.recordFailure(ctx, "n1", "ERR_COMPILE_API", "first");
        assertEquals(WorkflowPolicyGate.Verdict.CONTINUE,
                gate.recordFailure(ctx, "n1", "ERR_TEST_ASSERTION", "second"));
    }

    @Test
    void fingerprintIgnoresLineNumbersAndWhitespace() {
        String a = WorkflowPolicyGate.fingerprintKey("n1", "ERR_COMPILE_API", "error at Foo.java:42:  boom");
        String b = WorkflowPolicyGate.fingerprintKey("n1", "ERR_COMPILE_API", "error at Foo.java:77: boom");
        assertEquals(a, b);
    }

    @Test
    void unknownErrorCodeIsKeptInTheFingerprint() {
        String a = WorkflowPolicyGate.fingerprintKey("n1", "ERR_CUSTOM_CODE", "boom");
        String b = WorkflowPolicyGate.fingerprintKey("n1", "ERR_OTHER_CODE", "boom");
        assertNotEquals(a, b, "unknown codes must stay distinguishable");
    }
}
