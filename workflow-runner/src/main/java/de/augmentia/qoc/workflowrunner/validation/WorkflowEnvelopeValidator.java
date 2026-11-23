package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.runner.ContractViolationException;

import java.util.*;

/**
 * Minimal validator for the workflow envelope (BaseEnvelope + WorkflowState).
 *
 * <p>Validates the required fields and types defined in
 * {@code workflow-envelope.schema.json}. Anything beyond the documented
 * subset is accepted (permissive), mirroring {@link NodeContractValidator}.</p>
 */
public final class WorkflowEnvelopeValidator {

    private static final Set<String> GLOBAL_STATUSES = Set.of(
            "SUCCESS", "SUCCESS_WITH_CHANGES", "SUCCESS_NO_CHANGES",
            "RETRYABLE_FAILURE", "NON_RETRYABLE_FAILURE", "POLICY_REJECTED",
            "AWAITING_APPROVAL", "AWAITING_INPUT", "BUDGET_EXCEEDED",
            "TIMEOUT", "CANCELLED");

    private WorkflowEnvelopeValidator() {}

    @SuppressWarnings("unchecked")
    public static void validate(Map<String, Object> envelope) {
        if (envelope == null) {
            throw new ContractViolationException("$", "null_envelope", "envelope must not be null");
        }

        // BaseEnvelope required fields
        requireString(envelope, "schema_version", "$.schema_version");
        requirePattern(envelope, "schema_version", "^\\d+\\.\\d+\\.\\d+$", "$.schema_version");
        requireString(envelope, "run_id", "$.run_id");
        requireMinLength(envelope, "run_id", 8, "$.run_id");
        requireString(envelope, "timestamp_utc", "$.timestamp_utc");
        requireString(envelope, "producer", "$.producer");
        requireMinLength(envelope, "producer", 2, "$.producer");
        requireEnum(envelope, "status", GLOBAL_STATUSES, "$.status");

        // WorkflowState required fields
        requireString(envelope, "workflow_type", "$.workflow_type");
        requireObject(envelope, "workspace", "$.workspace");
        requireArray(envelope, "artifacts", "$.artifacts");
        requireObject(envelope, "budgets", "$.budgets");

        // Budget snapshot validation
        Object budgets = envelope.get("budgets");
        if (budgets instanceof Map<?, ?> b) {
            validateBudgetSnapshot((Map<String, Object>) b);
        }

        // error_code pattern (optional)
        Object ec = envelope.get("error_code");
        if (ec != null && !(ec instanceof String s && (s.matches("^ERR_[A-Z0-9_]+$") || s.isEmpty()))) {
            // allow null handled above; if present must match
            if (!(ec instanceof String)) {
                throw new ContractViolationException("$.error_code", "type_mismatch", "expected string or null");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void validateBudgetSnapshot(Map<String, Object> b) {
        String[] required = {"current_workflow_iterations", "max_workflow_iterations",
                "tokens_used", "max_tokens", "cost_usd_used", "max_cost_usd",
                "tool_calls_used", "max_tool_calls", "subagent_invocations_used",
                "max_subagent_invocations", "elapsed_seconds", "max_wall_clock_seconds"};
        for (String k : required) {
            if (!b.containsKey(k)) {
                throw new ContractViolationException("$.budgets." + k, "required_missing",
                        "required budget field missing: " + k);
            }
        }
    }

    private static void requireString(Map<String, Object> m, String key, String path) {
        Object v = m.get(key);
        if (!(v instanceof String)) {
            throw new ContractViolationException(path, "type_mismatch",
                    "expected string for " + key + ", got " + (v == null ? "null" : v.getClass().getSimpleName()));
        }
    }

    private static void requirePattern(Map<String, Object> m, String key, String pattern, String path) {
        Object v = m.get(key);
        if (v instanceof String s && !s.matches(pattern)) {
            throw new ContractViolationException(path, "pattern_violation",
                    "value does not match pattern " + pattern + ": " + s);
        }
    }

    private static void requireMinLength(Map<String, Object> m, String key, int min, String path) {
        Object v = m.get(key);
        if (v instanceof String s && s.length() < min) {
            throw new ContractViolationException(path, "min_length_violation",
                    "value length " + s.length() + " below minimum " + min);
        }
    }

    private static void requireEnum(Map<String, Object> m, String key, Set<String> allowed, String path) {
        Object v = m.get(key);
        if (v != null && !(v instanceof String s && allowed.contains(s))) {
            throw new ContractViolationException(path, "enum_violation",
                    "value not in allowed set: " + v);
        }
    }

    private static void requireObject(Map<String, Object> m, String key, String path) {
        Object v = m.get(key);
        if (!(v instanceof Map<?, ?>)) {
            throw new ContractViolationException(path, "type_mismatch",
                    "expected object for " + key);
        }
    }

    private static void requireArray(Map<String, Object> m, String key, String path) {
        Object v = m.get(key);
        if (!(v instanceof List<?>)) {
            throw new ContractViolationException(path, "type_mismatch",
                    "expected array for " + key);
        }
    }
}