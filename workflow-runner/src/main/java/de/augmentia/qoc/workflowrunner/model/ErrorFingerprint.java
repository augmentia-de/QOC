package de.augmentia.qoc.workflowrunner.model;

import java.util.Objects;

/**
 * Fehler-Fingerprint für Ping-Pong- und Retry-Erkennung.
 *
 * <p>Aus {@code (stageOrNode, errorCode, normalizedMessageOrFile)} berechnet.
 * Normalisierung entfernt Zeilennummern und Whitespace, damit identische
 * Fehlerbilder trotz unterschiedlicher Zeilennummern als gleich erkannt werden.</p>
 */
public record ErrorFingerprint(String stageOrNode, ErrorCode errorCode, String normalizedMessage) {

    public ErrorFingerprint {
        if (stageOrNode == null) stageOrNode = "";
        if (normalizedMessage == null) normalizedMessage = "";
        stageOrNode = stageOrNode.trim();
        normalizedMessage = normalize(normalizedMessage);
    }

    public static String normalize(String raw) {
        if (raw == null) return "";
        // Remove line numbers like ":42:" or "line 42"
        String s = raw.replaceAll(":\\d+:", ":");
        s = s.replaceAll("(?i)line\\s+\\d+", "line");
        // Collapse whitespace
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    public String key() {
        return stageOrNode + "|" + (errorCode == null ? "" : errorCode.name()) + "|" + normalizedMessage;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ErrorFingerprint that)) return false;
        return Objects.equals(stageOrNode, that.stageOrNode)
                && errorCode == that.errorCode
                && Objects.equals(normalizedMessage, that.normalizedMessage);
    }

    @Override
    public int hashCode() {
        return Objects.hash(stageOrNode, errorCode, normalizedMessage);
    }
}