package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryRoutingTest {

    private WorkflowContext ctxWith(Map<String, Object> state, Map<String, Object> nodeOutputs) {
        WorkflowContext ctx = new WorkflowContext();
        if (state != null) state.forEach(ctx::setState);
        if (nodeOutputs != null) nodeOutputs.forEach(ctx::setNodeOutput);
        return ctx;
    }

    @Test
    void rescopedRoutesToIncrementDispatcher() {
        WorkflowContext ctx = ctxWith(
                Map.of("lastStatus", "RESCOPED"),
                Map.of("n_blocker_handler", Map.of("outcome", "RESCOPED"))
        );
        assertTrue(ConditionEvaluator.matches("n_blocker_handler.output.outcome == 'RESCOPED'", ctx));
    }

    @Test
    void needsHumanRoutesToHitl() {
        WorkflowContext ctx = ctxWith(
                Map.of("lastStatus", "NEEDS_HUMAN"),
                Map.of("n_blocker_handler", Map.of("outcome", "NEEDS_HUMAN"))
        );
        assertTrue(ConditionEvaluator.matches("n_blocker_handler.output.outcome == 'NEEDS_HUMAN'", ctx));
    }

    @Test
    void unrecoverableRoutesToEnd() {
        WorkflowContext ctx = ctxWith(
                Map.of("lastStatus", "UNRECOVERABLE"),
                Map.of("n_blocker_handler", Map.of("outcome", "UNRECOVERABLE"))
        );
        assertTrue(ConditionEvaluator.matches("n_blocker_handler.output.outcome == 'UNRECOVERABLE'", ctx));
    }

    @Test
    void blockedOutcomeDetected() {
        WorkflowContext ctx = ctxWith(
                Map.of(),
                Map.of("n_build_loop", Map.of("outcome", "BLOCKED"))
        );
        assertTrue(ConditionEvaluator.matches("n_build_loop.output.outcome == 'BLOCKED'", ctx));
    }

    @Test
    void patchReadyNotBlocked() {
        WorkflowContext ctx = ctxWith(
                Map.of(),
                Map.of("n_build_loop", Map.of("outcome", "PATCH_READY"))
        );
        assertFalse(ConditionEvaluator.matches("n_build_loop.output.outcome == 'BLOCKED'", ctx));
    }

    @Test
    void combinedRecoveryCondition() {
        WorkflowContext ctx = ctxWith(
                Map.of("budget_ok", true),
                Map.of("n_verify", Map.of("gate_status", "FAIL_RECOVERABLE", "failed_stage", "COMPILE"))
        );
        assertTrue(ConditionEvaluator.matches(
                "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && n_verify.output.failed_stage != 'TEST_SMELL'", ctx));
    }

    @Test
    void recoveryCapEscalates() {
        WorkflowContext ctx = ctxWith(
                Map.of("recovery_count", 2),
                Map.of()
        );
        assertTrue(ConditionEvaluator.matches("recovery_count >= 2", ctx));
    }

    @Test
    void noRecoveryCapContinues() {
        WorkflowContext ctx = ctxWith(
                Map.of("recovery_count", 1),
                Map.of()
        );
        assertTrue(ConditionEvaluator.matches("recovery_count < 2", ctx));
    }

    @Test
    void highRiskRoutesToHitl() {
        WorkflowContext ctx = ctxWith(
                Map.of("hitl_required", true),
                Map.of("n_risk", Map.of("status", "CLASSIFIED", "final_risk_tier", "HIGH_RISK"))
        );
        assertTrue(ConditionEvaluator.matches("n_risk.output.status == 'CLASSIFIED'", ctx));
        assertTrue(ConditionEvaluator.matches("hitl_required", ctx));
    }

    @Test
    void passRoutesToRisk() {
        WorkflowContext ctx = ctxWith(
                Map.of(),
                Map.of("n_verify", Map.of("gate_status", "PASS"))
        );
        assertTrue(ConditionEvaluator.matches("n_verify.output.gate_status == 'PASS'", ctx));
    }
}
