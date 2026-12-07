package de.augmentia.qoc.workflowrunner.factory.gate;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Conservative command policy for deterministic workflow nodes.
 *
 * <p>Workflow definitions are authored by users. The gate/check runners must
 * not execute arbitrary shell strings from node arguments. The allowlist is
 * intentionally small and can be extended by the operator via
 * {@code engine.workflow.command-allowlist} (system property) or
 * {@code ENGINE_WORKFLOW_COMMAND_ALLOWLIST} (environment).</p>
 */
public final class CommandPolicy {

    private static final Set<String> DEFAULT_ALLOWED = Set.of(
            "mvn", "mvnw", "gradle", "gradlew", "npm", "npx", "node",
            "python", "python3", "pytest", "go", "cargo", "dotnet",
            "make", "cmake", "ninja", "git", "java", "javac",
            "true", "false", "echo");

    private CommandPolicy() {}

    /** @return null when allowed, otherwise a human-readable rejection. */
    public static String rejection(String command) {
        if (!enabled()) return null;
        if (command == null || command.isBlank()) return "command is blank";
        if (containsShellControl(command)) return "shell control operators are not allowed";
        String first = firstToken(command);
        if (first == null) return "command is blank";
        String normalized = Path.of(first).getFileName().toString().toLowerCase(Locale.ROOT);
        if (normalized.equals("sh") || normalized.equals("bash") || normalized.equals("zsh")
                || normalized.equals("cmd") || normalized.equals("cmd.exe")
                || normalized.equals("powershell") || normalized.equals("pwsh")) {
            return "shell interpreters are not allowed";
        }
        if (!allowed().contains(normalized)) {
            return "command is not allowlisted: " + normalized;
        }
        return null;
    }

    public static String rejection(java.util.List<String> command) {
        if (!enabled()) return null;
        if (command == null || command.isEmpty()) return "command is blank";
        return rejection(String.join(" ", command));
    }

    private static boolean enabled() {
        String value = System.getProperty("engine.workflow.command-policy.enabled");
        if (value == null || value.isBlank()) {
            value = System.getenv("ENGINE_WORKFLOW_COMMAND_POLICY_ENABLED");
        }
        return value == null || value.isBlank() || Boolean.parseBoolean(value.trim());
    }

    private static Set<String> allowed() {
        String configured = System.getProperty("engine.workflow.command-allowlist");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("ENGINE_WORKFLOW_COMMAND_ALLOWLIST");
        }
        if (configured == null || configured.isBlank()) return DEFAULT_ALLOWED;
        java.util.Set<String> result = new java.util.LinkedHashSet<>();
        for (String entry : configured.split(",")) {
            String value = entry.trim().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) result.add(value);
        }
        return result.isEmpty() ? DEFAULT_ALLOWED : Set.copyOf(result);
    }

    private static String firstToken(String command) {
        for (String token : command.trim().split("\\s+")) {
            if (!token.isBlank()) return token;
        }
        return null;
    }

    private static boolean containsShellControl(String command) {
        return command.indexOf(';') >= 0 || command.indexOf('|') >= 0
                || command.indexOf('&') >= 0 || command.indexOf('`') >= 0
                || command.indexOf('$') >= 0 || command.indexOf('>') >= 0
                || command.indexOf('<') >= 0 || command.indexOf('\n') >= 0
                || command.indexOf('\r') >= 0;
    }
}
