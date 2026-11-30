package de.augmentia.qoc.workflowrunner.factory.gate;

/**
 * Typed status values emitted by the factory gates.
 *
 * <p>Every gate returns exactly one of these values in its structured
 * {@code gate_status} field. The string form is the {@link #name()} in lower
 * case with underscores replaced by nothing (e.g. {@code FAIL_COMPILE}).
 * Workflow conditions and the {@code NodeRegistry.allowedStatuses} must use
 * these exact names.</p>
 */
public enum GateStatus {
    PASS,
    FAIL_COMPILE,
    FAIL_UNIT_TEST,
    TIMEOUT,
    FAIL_ARCHUNIT,
    FAIL_CLONE_OR_SMELL_REGRESSION,
    FAIL_REWARD_HACKING_DETECTED,
    FAIL_COVERAGE_DROP,
    FAIL_COVERAGE_MISSING,
    FAIL_BASELINE_MISSING,
    FAIL_SCHEMA_MIGRATION,
    FAIL_N_PLUS_ONE_THRESHOLD,
    FAIL_INTEGRATION_TEST,
    FAIL_NO_MIGRATION_COMMAND,
    FAIL_BREAKING_CONTRACT_CHANGE,
    FAIL_SECRET_DETECTED,
    FAIL_LICENSE,
    FAIL_CRITICAL_VULNERABILITY,
    FAIL_SKIPPED_REQUIRED_CHECK;

    /** The string form used in gate results and workflow conditions. */
    public String wire() {
        return name();
    }

    /** Parses a wire string; returns null for unknown values. */
    public static GateStatus fromWire(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return GateStatus.valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
