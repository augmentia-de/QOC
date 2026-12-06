package de.augmentia.oc.engine.core.model;

/**
 * Controls how a fact write handles an active fact with the same scope,
 * entity and relation but a different value.
 */
public enum MemoryConflictPolicy {
    /** Legacy behavior: retire the conflicting active facts. */
    RETIRE_ON_CONFLICT("retire-on-conflict"),
    /** Keep multiple active values for the same entity/relation. */
    MULTI_VALUE("multi-value"),
    /** Reject the write with an {@link IllegalArgumentException}. */
    REJECT("reject");

    private final String configValue;

    MemoryConflictPolicy(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    public static MemoryConflictPolicy parse(String raw) {
        if (raw == null || raw.isBlank()) return RETIRE_ON_CONFLICT;
        String normalized = raw.trim().toLowerCase(java.util.Locale.ROOT)
                .replace('_', '-');
        return switch (normalized) {
            case "retire", "retire-on-conflict", "single", "single-value" -> RETIRE_ON_CONFLICT;
            case "multi", "multi-value", "multivalue", "many" -> MULTI_VALUE;
            case "reject", "reject-conflict" -> REJECT;
            default -> throw new IllegalArgumentException(
                    "unknown memory conflict policy: " + raw);
        };
    }

    @Override
    public String toString() {
        return configValue;
    }
}
