package de.augmentia.qoc.cli.output;

/** ANSI color policy. */
public enum ColorMode {
    AUTO,
    ALWAYS,
    NEVER;

    public static ColorMode parse(String value) {
        if (value == null || value.isBlank()) return AUTO;
        return switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "auto" -> AUTO;
            case "always", "on", "true" -> ALWAYS;
            case "never", "off", "false" -> NEVER;
            default -> throw new IllegalArgumentException(
                    "unknown color mode '" + value + "' (expected auto|always|never)");
        };
    }

    public boolean enabledFor(boolean tty) {
        if (this == ALWAYS) return true;
        if (this == NEVER) return false;
        String noColor = System.getenv("NO_COLOR");
        if (noColor != null && !noColor.isBlank()) return false;
        String term = System.getenv("TERM");
        if ("dumb".equalsIgnoreCase(term)) return false;
        return tty;
    }
}
