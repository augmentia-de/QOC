package de.augmentia.qoc.workflowrunner.model;

/**
 * Kanonische Fehlercodes der Java Software Factory (error_catalog.yaml).
 *
 * <p>Jeder Code ist einem {@link GlobalStatus} zugeordnet und bestimmt,
 * ob ein Retry sinnvoll ist und welche Recovery-Maßnahme greift.</p>
 */
public enum ErrorCode {
    /** Test gelöscht / @Disabled / Excludes geändert. */
    ERR_REWARD_HACKING(GlobalStatus.NON_RETRYABLE_FAILURE, false),
    /** Zirkuläre Modulabhängigkeiten im Build. */
    ERR_CIRCULAR_DEPS(GlobalStatus.NON_RETRYABLE_FAILURE, false),
    /** Inkompatible API oder fehlender Import nach Upgrade. */
    ERR_COMPILE_API(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Fachlicher oder Verhaltens-Test schlägt fehl. */
    ERR_TEST_ASSERTION(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Zu viele SQL-Statements (N+1). */
    ERR_N_PLUS_ONE_QUERY(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Inkonsistente Flyway/Liquibase- oder DB-Änderung. */
    ERR_SCHEMA_CONFLICT(GlobalStatus.AWAITING_APPROVAL, false),
    /** Unbeabsichtigter Bruch von OpenAPI/Avro/Protobuf. */
    ERR_CONTRACT_BREAK(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Schichtverletzung, Zyklus oder unerlaubte Dependency. */
    ERR_ARCHUNIT_VIOLATION(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Neue Code-Klone (≥5 Zeilen) oder Smell-Zuwachs. */
    ERR_SMELL_OR_CLONE(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Verwundbare Dependency (CVSS ≥ 7.0). */
    ERR_CVE_CRITICAL(GlobalStatus.RETRYABLE_FAILURE, true),
    /** Verbotene Lizenz, Secret oder gesperrter Pfad. */
    ERR_POLICY_VIOLATION(GlobalStatus.POLICY_REJECTED, false);

    private final GlobalStatus status;
    private final boolean retryable;

    ErrorCode(GlobalStatus status, boolean retryable) {
        this.status = status;
        this.retryable = retryable;
    }

    public GlobalStatus status() { return status; }
    public boolean retryable() { return retryable; }

    public static ErrorCode fromString(String code) {
        if (code == null || code.isBlank()) return null;
        String normalized = code.trim().toUpperCase();
        if (!normalized.startsWith("ERR_")) normalized = "ERR_" + normalized;
        try {
            return ErrorCode.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}