package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.factory.buildtool.BuildToolDetector;
import de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy;
import de.augmentia.qoc.workflowrunner.config.FactoryData;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Resolves the build/test command for a gate node.
 *
 * <p>Precedence (high → low):</p>
 * <ol>
 *   <li>{@code command}/{@code build_command} from node args / input / overrides</li>
 *   <li>Technology profile ({@code factory-policy.yaml: technology.commands})</li>
 *   <li>Build-tool detection (wrapper-aware: {@code ./mvnw}, {@code ./gradlew})</li>
 * </ol>
 *
 * <p>Test levels: {@code unit} (compile+unit), {@code integration}
 * ({@code verify -DskipITs=false}), {@code full} ({@code verify}).</p>
 */
public final class GateCommandResolver {

    private GateCommandResolver() {}

    public enum TestLevel { UNIT, INTEGRATION, FULL }

    public record Result(String command, TestLevel testLevel, String source, boolean found) {
        public Result {
            command = command == null ? "" : command;
            testLevel = testLevel == null ? TestLevel.UNIT : testLevel;
            source = source == null ? "" : source;
        }
    }

    public static Result resolve(Map<String, Object> opts, Path workspace, FactoryPolicy.Technology technology) {
        String rawCommand = GateOptions.string(opts, "command", "build_command", "buildCommand");
        String levelStr = GateOptions.string(opts, "test_level", "testLevel");
        TestLevel level = parseLevel(levelStr);

        // 1. Explicit command from node args / input / overrides.
        if (!rawCommand.isBlank()) {
            String cmd = applyLevel(rawCommand, level, workspace);
            return new Result(cmd, level, "node-args", true);
        }

        // 2. Technology profile.
        if (technology != null && technology.commands() != null) {
            String profileCmd = technology.commands().test();
            if (!profileCmd.isBlank()) {
                String cmd = applyLevel(profileCmd, level, workspace);
                return new Result(cmd, level, "profile", true);
            }
        }

        // 3. Build-tool detection (wrapper-aware).
        BuildToolDetector.Result build = BuildToolDetector.detect(workspace);
        String cmd = switch (build.kind()) {
            case MAVEN -> build.wrapper() ? "./mvnw test" : "mvn test";
            case GRADLE -> build.wrapper() ? "./gradlew test" : "gradle test";
            case UNKNOWN -> "";
        };
        if (cmd.isBlank()) {
            return new Result("", level, "none", false);
        }
        cmd = applyLevel(cmd, level, workspace);
        return new Result(cmd, level, "detect", true);
    }

    /**
     * Resolves a module subdirectory. If {@code module_path} is set, the
     * workspace is resolved relative to it (must stay inside the workspace).
     */
    public static Path resolveWorkspace(Path workspace, Map<String, Object> opts) {
        if (workspace == null) return null;
        String modulePath = GateOptions.string(opts, "module_path", "modulePath", "module");
        if (modulePath.isBlank()) return workspace;
        Path resolved = workspace.resolve(modulePath).normalize();
        if (!resolved.startsWith(workspace)) return workspace;
        return resolved;
    }

    private static TestLevel parseLevel(String s) {
        if (s == null) return TestLevel.UNIT;
        return switch (s.trim().toLowerCase()) {
            case "integration", "it" -> TestLevel.INTEGRATION;
            case "full", "verify" -> TestLevel.FULL;
            default -> TestLevel.UNIT;
        };
    }

    private static String applyLevel(String base, TestLevel level, Path workspace) {
        if (level == TestLevel.UNIT || base == null || base.isBlank()) return base;
        String trimmed = base.trim();
        // Only transform standard test commands; custom commands are used verbatim.
        boolean isMaven = trimmed.contains("mvn") || trimmed.contains("mvnw");
        boolean isGradle = trimmed.contains("gradle") || trimmed.contains("gradlew");
        if (!isMaven && !isGradle) return base;
        if (isMaven) {
            if (trimmed.endsWith("test") || trimmed.contains(" test")) {
                String prefix = trimmed.substring(0, trimmed.lastIndexOf("test"));
                if (level == TestLevel.INTEGRATION) return prefix + "verify -DskipITs=false";
                return prefix + "verify";
            }
        }
        if (isGradle) {
            if (trimmed.endsWith("test") || trimmed.contains(" test")) {
                String prefix = trimmed.substring(0, trimmed.lastIndexOf("test"));
                return prefix + "check";
            }
        }
        return base;
    }
}
