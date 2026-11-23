package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.runner.ContractViolationException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowEnvelopeValidatorTest {

    private Map<String, Object> validEnvelope() {
        Map<String, Object> budgets = new java.util.HashMap<>();
        budgets.put("current_workflow_iterations", 0);
        budgets.put("max_workflow_iterations", 8);
        budgets.put("tokens_used", 0);
        budgets.put("max_tokens", 450000);
        budgets.put("cost_usd_used", 0.0);
        budgets.put("max_cost_usd", 15.0);
        budgets.put("tool_calls_used", 0);
        budgets.put("max_tool_calls", 120);
        budgets.put("subagent_invocations_used", 0);
        budgets.put("max_subagent_invocations", 18);
        budgets.put("elapsed_seconds", 0.0);
        budgets.put("max_wall_clock_seconds", 2400.0);

        Map<String, Object> env = new java.util.HashMap<>();
        env.put("schema_version", "1.0.0");
        env.put("run_id", "12345678abcd");
        env.put("timestamp_utc", "2026-11-23T10:00:00Z");
        env.put("producer", "orchestrator");
        env.put("status", "SUCCESS");
        env.put("workflow_type", "BROWNFIELD_EXTENSION");
        env.put("workspace", Map.of("root", "/tmp/ws"));
        env.put("artifacts", List.of());
        env.put("budgets", budgets);
        return env;
    }

    @Test
    void validEnvelopePasses() {
        assertDoesNotThrow(() -> WorkflowEnvelopeValidator.validate(validEnvelope()));
    }

    @Test
    void missingRunIdThrows() {
        Map<String, Object> e = new java.util.HashMap<>(validEnvelope());
        e.remove("run_id");
        assertThrows(ContractViolationException.class, () -> WorkflowEnvelopeValidator.validate(e));
    }

    @Test
    void invalidStatusThrows() {
        Map<String, Object> e = new java.util.HashMap<>(validEnvelope());
        e.put("status", "BOGUS");
        assertThrows(ContractViolationException.class, () -> WorkflowEnvelopeValidator.validate(e));
    }

    @Test
    void invalidSchemaVersionThrows() {
        Map<String, Object> e = new java.util.HashMap<>(validEnvelope());
        e.put("schema_version", "1.0");
        assertThrows(ContractViolationException.class, () -> WorkflowEnvelopeValidator.validate(e));
    }

    @Test
    void nullEnvelopeThrows() {
        assertThrows(ContractViolationException.class, () -> WorkflowEnvelopeValidator.validate(null));
    }
}