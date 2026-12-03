package de.augmentia.qoc.workflowrunner.factory.patch;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Deterministic validation of a directly written workspace change.
 *
 * <p>An implementation agent may write files itself (instead of returning a
 * unified diff). That is friendlier to the model, but it bypasses
 * {@link PatchApplier}'s path policy. This validator closes the gap:</p>
 * <ul>
 *   <li>reads the real {@code git status} of the workspace;</li>
 *   <li>applies the same hard path policy as {@link PatchApplier};</li>
 *   <li>enforces an optional allow-list or the plan's {@code target_packages};</li>
 *   <li>compares the agent's reported {@code changed_files} with the real diff
 *       (unreported files are warnings, invented files are errors);</li>
 *   <li>checks the shape of the reported {@code changed_symbols}.</li>
 * </ul>
 */
public final class ChangeSurfaceValidator {

    private static final int GIT_TIMEOUT_SECONDS = 15;

    private static final List<String> PROTECTED_PREFIXES = List.of(
            "src/test/",
            "src/it/",
            "src/integration-test/",
            "contracts/",
            "src/main/resources/contracts/",
            "db/migration/",
            "src/main/resources/db/migration/",
            ".github/",
            ".gitlab/",
            ".qoc/",
            ".factory/"
    );

    private static final Set<String> PROTECTED_FILE_NAMES = Set.of(
            "pom.xml",
            "build.gradle",
            "build.gradle.kts",
            "settings.gradle",
            "settings.gradle.kts",
            "gradle.properties",
            "AGENTS.md"
    );

    private static final Set<String> CHANGE_TYPES = Set.of("ADD", "MODIFY", "EXTEND", "DELETE");

    /** Result of one change-surface validation. */
    public record Result(
            boolean valid,
            List<String> errors,
            List<String> warnings,
            List<String> actualChangedFiles,
            List<String> reportedChangedFiles
    ) {
        public Result {
            errors = errors == null ? List.of() : List.copyOf(errors);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            actualChangedFiles = actualChangedFiles == null ? List.of() : List.copyOf(actualChangedFiles);
            reportedChangedFiles = reportedChangedFiles == null ? List.of() : List.copyOf(reportedChangedFiles);
        }
    }

    public Result validate(Path workspace, Map<String, Object> input) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (workspace == null || !Files.isDirectory(workspace)) {
            errors.add("workspace_path is missing or not a directory");
            return new Result(false, errors, warnings, List.of(), List.of());
        }

        List<String> actual = gitStatus(workspace, errors);
        if (actual == null) {
            return new Result(false, errors, warnings, List.of(), List.of());
        }

        List<String> reported = strings(opt(input, "changed_files", "changedFiles"));
        List<String> allowlist = strings(opt(input,
                "path_allowlist", "pathAllowlist", "allowed_paths", "allowedPaths"));
        List<String> targetPackages = strings(opt(input, "target_packages", "targetPackages"));
        boolean requireChanges = boolOpt(input, "require_changes", true);

        if (requireChanges && actual.isEmpty()) {
            errors.add("no workspace changes detected");
        }

        List<String> protectedBuildPaths = PatchApplier.protectedBuildPaths();
        for (String path : actual) {
            String violation = PatchApplier.hardPolicyViolation(path, protectedBuildPaths);
            if (violation == null) violation = protectedPathViolation(path);
            if (violation != null) {
                errors.add(violation);
                continue;
            }
            if (!allowlist.isEmpty()) {
                if (!PatchApplier.matchesAny(path, allowlist)) {
                    errors.add("path not in path_allowlist: " + path);
                }
            } else if (!targetPackages.isEmpty() && !matchesTargetPackage(path, targetPackages)) {
                errors.add("path outside target_packages: " + path);
            }
        }

        Set<String> actualSet = new LinkedHashSet<>(actual);
        Set<String> reportedSet = new LinkedHashSet<>(reported);
        for (String file : reportedSet) {
            if (!actualSet.contains(file)) {
                errors.add("reported changed file was not modified: " + file);
            }
        }
        for (String file : actualSet) {
            if (!reportedSet.isEmpty() && !reportedSet.contains(file)) {
                warnings.add("modified file was not reported by the agent: " + file);
            }
        }
        if (reported.isEmpty() && !actual.isEmpty()) {
            warnings.add("agent did not report changed_files");
        }

        Object symbols = opt(input, "changed_symbols", "changedSymbols");
        if (symbols instanceof List<?> list) {
            validateSymbols(list, actualSet, errors, warnings);
        } else if (!actual.isEmpty()) {
            warnings.add("agent did not report changed_symbols");
        }

        return new Result(errors.isEmpty(), errors, warnings, actual, reported);
    }

    private static void validateSymbols(List<?> symbols, Set<String> actualSet,
                                        List<String> errors, List<String> warnings) {
        for (int i = 0; i < symbols.size(); i++) {
            Object item = symbols.get(i);
            String where = "changed_symbols[" + i + "]";
            if (!(item instanceof Map<?, ?> map)) {
                errors.add(where + " must be an object");
                continue;
            }
            if (text(map.get("fqn")).isBlank()) {
                errors.add(where + ".fqn is required");
            }
            if (text(map.get("signature")).isBlank()) {
                errors.add(where + ".signature is required");
            }
            String changeType = text(map.get("change_type")).toUpperCase(Locale.ROOT);
            if (!CHANGE_TYPES.contains(changeType)) {
                errors.add(where + ".change_type is invalid: " + text(map.get("change_type")));
            }
            String file = text(map.get("file"));
            if (file.isBlank()) {
                errors.add(where + ".file is required");
            } else if (!actualSet.contains(file)) {
                warnings.add(where + ".file is not part of the actual diff: " + file);
            }
            Integer line = integer(map.get("line"));
            if (line != null && line < 1) {
                errors.add(where + ".line must be >= 1");
            }
        }
    }

    private static String protectedPathViolation(String path) {
        String normalized = path.replace('\\', '/');
        String lower = normalized.toLowerCase(Locale.ROOT);
        for (String prefix : PROTECTED_PREFIXES) {
            if (lower.startsWith(prefix) || lower.contains("/" + prefix)) {
                return "blocked protected path: " + path;
            }
        }
        int slash = lower.lastIndexOf('/');
        String fileName = slash < 0 ? lower : lower.substring(slash + 1);
        if (PROTECTED_FILE_NAMES.contains(fileName)) {
            return "blocked protected file: " + path;
        }
        return null;
    }

    private static boolean matchesTargetPackage(String path, List<String> targetPackages) {
        String normalized = path.replace('\\', '/');
        String relative;
        int marker = normalized.indexOf("/src/main/java/");
        if (marker >= 0) {
            relative = normalized.substring(marker + "/src/main/java/".length());
        } else if (normalized.startsWith("src/main/java/")) {
            relative = normalized.substring("src/main/java/".length());
        } else if (normalized.contains("/src/main/resources/")
                || normalized.startsWith("src/main/resources/")) {
            return true;
        } else {
            return false;
        }
        for (String pkg : targetPackages) {
            String prefix = pkg.replace('.', '/') + "/";
            if (relative.startsWith(prefix)) return true;
        }
        return false;
    }

    private static List<String> gitStatus(Path workspace, List<String> errors) {
        try {
            ProcessBuilder builder = new ProcessBuilder(
                    "git", "-C", workspace.toString(),
                    "-c", "core.quotePath=false",
                    "status", "--porcelain=v1", "--untracked-files=all");
            builder.redirectErrorStream(true);
            Process process = builder.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                errors.add("git status timed out after " + GIT_TIMEOUT_SECONDS + "s");
                return null;
            }
            if (process.exitValue() != 0) {
                errors.add("git status failed: " + output.trim());
                return null;
            }

            Set<String> files = new LinkedHashSet<>();
            for (String line : output.split("\\R")) {
                if (line.length() < 4) continue;
                String path = line.substring(3).trim();
                if (path.isEmpty()) continue;
                int rename = path.indexOf(" -> ");
                if (rename >= 0) path = path.substring(rename + 4).trim();
                path = PatchApplier.unquote(path).replace('\\', '/');
                if (!path.isEmpty()) files.add(path);
            }
            List<String> result = new ArrayList<>(files);
            result.sort(String::compareTo);
            return result;
        } catch (Exception e) {
            errors.add("cannot read git status: " + e.getMessage());
            return null;
        }
    }

    private static Object opt(Map<String, Object> input, String... names) {
        if (input == null || names == null) return null;
        for (String name : names) {
            if (input.containsKey(name)) return input.get(name);
        }
        return null;
    }

    private static List<String> strings(Object value) {
        if (value == null) return List.of();
        if (value instanceof Collection<?> collection) {
            List<String> out = new ArrayList<>();
            for (Object item : collection) {
                if (item != null) {
                    String text = String.valueOf(item).trim();
                    if (!text.isEmpty()) out.add(text);
                }
            }
            return out;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) return List.of();
        return List.of(text.split("\\s*,\\s*"));
    }

    private static boolean boolOpt(Map<String, Object> input, String name, boolean fallback) {
        Object value = input == null ? null : input.get(name);
        if (value instanceof Boolean b) return b;
        if (value instanceof String s && !s.isBlank()) return Boolean.parseBoolean(s.trim());
        return fallback;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static Integer integer(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value instanceof String string) {
            try {
                return Integer.parseInt(string.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
