package de.augmentia.qoc.workflowrunner.runner;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConditionEvaluatorTruthTableTest {

    private WorkflowContext ctxWith(String key, Object value) {
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState(key, value);
        return ctx;
    }

    @Test
    void andOperator() {
        WorkflowContext ctx = ctxWith("a", "x");
        ctx.setState("b", "y");
        assertTrue(ConditionEvaluator.matches("state.a == 'x' && state.b == 'y'", ctx));
        assertFalse(ConditionEvaluator.matches("state.a == 'x' && state.b == 'z'", ctx));
        assertFalse(ConditionEvaluator.matches("state.a == 'z' && state.b == 'y'", ctx));
    }

    @Test
    void orOperator() {
        WorkflowContext ctx = ctxWith("a", "x");
        ctx.setState("b", "y");
        assertTrue(ConditionEvaluator.matches("state.a == 'x' || state.b == 'z'", ctx));
        assertTrue(ConditionEvaluator.matches("state.a == 'z' || state.b == 'y'", ctx));
        assertFalse(ConditionEvaluator.matches("state.a == 'z' || state.b == 'z'", ctx));
    }

    @Test
    void notOperator() {
        WorkflowContext ctx = ctxWith("flag", "true");
        assertTrue(ConditionEvaluator.matches("!state.flag == 'false'", ctx));
        assertFalse(ConditionEvaluator.matches("!state.flag == 'true'", ctx));
    }

    @Test
    void parentheses() {
        WorkflowContext ctx = ctxWith("a", "x");
        ctx.setState("b", "y");
        ctx.setState("c", "z");
        assertTrue(ConditionEvaluator.matches("(state.a == 'x' || state.b == 'z') && state.c == 'z'", ctx));
        assertFalse(ConditionEvaluator.matches("(state.a == 'z' || state.b == 'z') && state.c == 'z'", ctx));
        assertTrue(ConditionEvaluator.matches("!(state.a == 'z')", ctx));
    }

    @Test
    void outcomeAlias() {
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("lastOutcome", "PATCH_READY");
        assertTrue(ConditionEvaluator.matches("outcome == 'PATCH_READY'", ctx));
        assertFalse(ConditionEvaluator.matches("outcome == 'BLOCKED'", ctx));
    }

    @Test
    void outcomeFallsBackToStatus() {
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("lastStatus", "VALID");
        assertTrue(ConditionEvaluator.matches("outcome == 'VALID'", ctx));
    }

    @Test
    void bareIdentifierTruthiness() {
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("all_increments_completed", true);
        assertTrue(ConditionEvaluator.matches("all_increments_completed", ctx));
        ctx.setState("all_increments_completed", false);
        assertFalse(ConditionEvaluator.matches("all_increments_completed", ctx));
    }

    @Test
    void negatedBareIdentifier() {
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("all_increments_completed", false);
        assertTrue(ConditionEvaluator.matches("!all_increments_completed", ctx));
    }

    @Test
    void nodeOutputInBoolean() {
        WorkflowContext ctx = new WorkflowContext();
        ctx.setNodeOutput("n_verify", Map.of("gate_status", "PASS"));
        ctx.setState("budget_ok", true);
        assertTrue(ConditionEvaluator.matches(
                "n_verify.output.gate_status == 'PASS' && budget_ok", ctx));
        assertFalse(ConditionEvaluator.matches(
                "n_verify.output.gate_status == 'FAIL' && budget_ok", ctx));
    }

    @Test
    void invalidSyntaxThrowsParseExceptionNotCrash() {
        WorkflowContext ctx = new WorkflowContext();
        // unbalanced paren -> false (fallback legacy), no exception
        assertFalse(ConditionEvaluator.matches("state.x == 'y' && (state.z == 'a'", ctx));
    }

    @Test
    void validateSyntaxValid() {
        assertTrue(ConditionEvaluator.validateSyntax("state.a == 'x' && state.b == 'y'").isEmpty());
        assertTrue(ConditionEvaluator.validateSyntax("!(status == 'FAIL') || outcome == 'OK'").isEmpty());
        assertTrue(ConditionEvaluator.validateSyntax("").isEmpty());
    }

    @Test
    void validateSyntaxInvalid() {
        assertFalse(ConditionEvaluator.validateSyntax("state.a == 'x' &&").isEmpty());
        assertFalse(ConditionEvaluator.validateSyntax("state.a == 'x' (").isEmpty());
    }
}
