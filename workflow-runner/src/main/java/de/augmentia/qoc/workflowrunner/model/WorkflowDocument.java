package de.augmentia.qoc.workflowrunner.model;

import java.util.Map;

/**
 * Portable workflow document envelope.
 *
 * <p>The document carries the executable workflow, its content hash and a
 * namespaced extension bag. The current {@link WorkflowDefinition} remains the
 * graph payload; a future schema can replace it without changing the envelope.</p>
 */
public record WorkflowDocument(
        String format,
        int schemaVersion,
        String exportedAt,
        String contentHash,
        WorkflowDefinition workflow,
        Map<String, Object> extensions
) {
    public static final String FORMAT = "qoc.workflow";
    public static final int SCHEMA_VERSION = 1;

    public WorkflowDocument {
        if (format == null || format.isBlank()) format = FORMAT;
        if (schemaVersion <= 0) schemaVersion = SCHEMA_VERSION;
        if (exportedAt == null) exportedAt = "";
        if (contentHash == null) contentHash = "";
        if (workflow == null) throw new IllegalArgumentException("workflow must not be null");
        if (extensions == null) extensions = Map.of();
        else if (!(extensions instanceof java.util.LinkedHashMap)) {
            extensions = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(extensions));
        }
    }
}
