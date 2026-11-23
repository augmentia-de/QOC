package de.augmentia.qoc.workflowrunner.model;

/**
 * Kanonische globale Statuswerte der Java Software Factory.
 *
 * <p>Jeder Node, Subworkflow und Subagent mappt seine internen Diagnose-/Tool-Codes
 * auf diese Werte, damit die Engine einheitlich reagieren kann.</p>
 */
public enum GlobalStatus {
    /** Schritt/Lauf erfolgreich ohne Code-Änderung. */
    SUCCESS,
    /** Schritt/Lauf erfolgreich mit reproduzierbaren Änderungen. */
    SUCCESS_WITH_CHANGES,
    /** Prüfung/Transformation lief sauber, keine Änderungen nötig. */
    SUCCESS_NO_CHANGES,
    /** Technischer/semantischer Fehler, durch Nacharbeit behebbar. */
    RETRYABLE_FAILURE,
    /** Struktureller Defekt oder Reward Hacking — nicht wiederholbar. */
    NON_RETRYABLE_FAILURE,
    /** Verstoß gegen Governance/Sicherheit/Lizenz. */
    POLICY_REJECTED,
    /** Menschliche Freigabe erforderlich (HITL). */
    AWAITING_APPROVAL,
    /** Spezifikation/Kontext unvollständig — Rückfrage an Auftraggeber. */
    AWAITING_INPUT,
    /** Iterations-/Token-/Tool-Call-/Kostenlimit erreicht. */
    BUDGET_EXCEEDED,
    /** Maximale Laufzeit überschritten. */
    TIMEOUT,
    /** Expliziter Abbruch durch Nutzer/System/Orchestrator. */
    CANCELLED
}