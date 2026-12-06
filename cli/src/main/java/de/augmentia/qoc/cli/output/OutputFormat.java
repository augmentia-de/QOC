package de.augmentia.qoc.cli.output;

/** Output format for command results and streamed events. */
public enum OutputFormat {
    AUTO,
    TEXT,
    PRETTY,
    PLAIN,
    JSON,
    JSONL,
    MARKDOWN;

    public static OutputFormat parse(String value) {
        if (value == null || value.isBlank()) return AUTO;
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "auto" -> AUTO;
            case "text" -> TEXT;
            case "pretty", "rich" -> PRETTY;
            case "plain" -> PLAIN;
            case "json" -> JSON;
            case "jsonl", "ndjson" -> JSONL;
            case "markdown", "md" -> MARKDOWN;
            default -> throw new IllegalArgumentException(
                    "unknown format '" + value + "' (expected auto|text|pretty|plain|json|jsonl|markdown)");
        };
    }

    public boolean isStructured() {
        return this == JSON || this == JSONL;
    }
}
