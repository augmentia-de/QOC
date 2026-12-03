package de.augmentia.qoc.workflowrunner.factory.patch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Deterministic, policy-checked application of a unified diff.
 *
 * <p>The applier never trusts the diff headers. It extracts every touched path,
 * normalises it, rejects traversal/absolute paths, applies the hard path policy
 * and only then asks git to validate and apply the patch. A rejected patch is
 * not passed to git at all, so a policy violation cannot leave the workspace in
 * a half-changed state.</p>
 *
 * <p>Supported diff forms: {@code git diff} headers ({@code diff --git a/... b/...})
 * and plain unified diffs ({@code --- a/...} / {@code +++ b/...}). Quoted git
 * paths are unquoted before policy evaluation.</p>
 */
public final class PatchApplier {

    /** Result of one apply attempt. */
    public enum Outcome {
        PATCH_APPLIED,
        PATH_POLICY_VIOLATION,
        PATCH_CONFLICT
    }

    /** Structured outcome of one apply attempt. */
    public record Result(
            Outcome outcome,
            String patchStatus,
            List<String> appliedFiles,
            List<String> violatedPaths,
            String conflictDetails
    ) {
        public Result {
            if (patchStatus == null) patchStatus = "";
            appliedFiles = appliedFiles == null ? List.of() : List.copyOf(appliedFiles);
            violatedPaths = violatedPaths == null ? List.of() : List.copyOf(violatedPaths);
        }

        public boolean applied() {
            return outcome == Outcome.PATCH_APPLIED;
        }
    }

    private static final int GIT_TIMEOUT_SECONDS = 30;

    /** Build files and policy sources that a generated code patch must never change. */
    private static final Set<String> BLOCKED_FILE_NAMES = Set.of(
            "execution_policy.yaml",
            "execution_policy.yml",
            "node_registry.yaml",
            "node_registry.yml",
            "policy.yaml",
            "policy.yml",
            "policy.json",
            "policy.toml",
            "execution_policy.toml",
            "policy_rules.yaml",
            "policy_rules.yml",
            "policy-rules.yaml",
            "policy-rules.yml",
            "factory-policy.yaml",
            "factory-policy.yml",
            "factory-policy.json",
            "factory_policy.yaml",
            "factory_policy.yml",
            "quality_thresholds.json",
            "bom_versions.json",
            "error_catalog.yaml",
            "error_catalog.yml",
            "allowed_licenses.json",
            ".gitlab-ci.yml",
            "jenkinsfile",
            "azure-pipelines.yml"
    );

    /** Directories whose contents are governance/policy material. */
    private static final Set<String> BLOCKED_DIRECTORIES = Set.of(
            ".git",
            ".github",
            ".gitlab",
            ".qoc",
            ".factory"
    );

    public Result apply(Path workspace, String candidatePatch) {
        return apply(workspace, candidatePatch, List.of());
    }

    /**
     * Applies a unified diff to a workspace.
     *
     * @param workspace       repository/worktree root
     * @param candidatePatch  unified diff text
     * @param pathAllowlist   optional glob/prefix allowlist; empty means "all
     *                        paths that pass the hard policy"
     */
    public Result apply(Path workspace, String candidatePatch, List<String> pathAllowlist) {
        List<String> allowlist = pathAllowlist == null ? List.of() : pathAllowlist;
        if (workspace == null) {
            return conflict("workspace_path is required");
        }
        Path root = workspace.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            return conflict("workspace_path is not a directory: " + root);
        }
        if (candidatePatch == null || candidatePatch.isBlank()) {
            return conflict("candidate_patch is empty");
        }

        List<String> touched;
        try {
            touched = touchedPaths(candidatePatch);
        } catch (IllegalArgumentException e) {
            return conflict(e.getMessage());
        }
        if (touched.isEmpty()) {
            return conflict("candidate_patch does not contain a recognisable unified diff path");
        }

        List<String> protectedBuildPaths = protectedBuildPaths();

        List<String> violations = new ArrayList<>();
        for (String path : touched) {
            String problem = hardPolicyViolation(path, protectedBuildPaths);
            if (problem != null) {
                violations.add(path);
                continue;
            }
            if (!allowlist.isEmpty() && !matchesAny(path, allowlist)) {
                violations.add(path);
            }
        }
        if (!violations.isEmpty()) {
            return new Result(Outcome.PATH_POLICY_VIOLATION, "REJECTED_PATH_POLICY",
                    List.of(), violations, "Patch touches blocked or non-allowlisted paths");
        }

        String checkError = runGit(root, true, candidatePatch, detectStrip(candidatePatch));
        if (checkError != null) {
            return new Result(Outcome.PATCH_CONFLICT, "CONFLICT",
                    List.of(), List.of(), checkError);
        }
        String applyError = runGit(root, false, candidatePatch, detectStrip(candidatePatch));
        if (applyError != null) {
            return new Result(Outcome.PATCH_CONFLICT, "CONFLICT",
                    List.of(), List.of(), applyError);
        }
        return new Result(Outcome.PATCH_APPLIED, "APPLIED", touched, List.of(), null);
    }

    /**
     * Extracts the normalised file paths touched by a unified diff.
     *
     * @throws IllegalArgumentException when a path is absolute or contains a
     *         {@code ..} segment
     */
    public static List<String> touchedPaths(String patch) {
        if (patch == null || patch.isBlank()) return List.of();
        Set<String> paths = new LinkedHashSet<>();
        String[] lines = patch.split("\\R", -1);
        int strip = detectStrip(patch);
        boolean inHunk = false;
        boolean hasGitHeader = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.startsWith("diff --git ")) {
                inHunk = false;
                hasGitHeader = true;
                List<String> tokens = splitGitTokens(line.substring("diff --git ".length()));
                if (tokens.size() >= 2) {
                    addPath(paths, tokens.get(0), strip);
                    addPath(paths, tokens.get(1), strip);
                }
                continue;
            }
            if (line.startsWith("@@")) {
                inHunk = true;
                continue;
            }
            // A plain unified diff has no "diff --git" line. Its file header is
            // the pair "--- ..." / "+++ ..." followed by the first hunk. Only
            // treat such a pair as a header; a deleted/added source line that
            // happens to start with "--- " or "+++ " must not become a path.
            if (hasGitHeader) continue;
            boolean fileHeader = !inHunk || startsPlainFileHeader(lines, i);
            if (fileHeader && (line.startsWith("--- ") || line.startsWith("+++ "))) {
                if (line.startsWith("--- ")) inHunk = false;
                String token = firstPathToken(line.substring(4));
                addPath(paths, token, strip);
            }
        }
        return List.copyOf(paths);
    }

    private static boolean startsPlainFileHeader(String[] lines, int index) {
        if (index + 2 >= lines.length) return false;
        return lines[index].startsWith("--- ")
                && lines[index + 1].startsWith("+++ ")
                && lines[index + 2].startsWith("@@");
    }

    private static void addPath(Set<String> paths, String raw, int strip) {
        String path = normalisePath(raw, strip);
        if (path == null) return;
        paths.add(path);
    }

    /** Returns a normalised path, or {@code null} for /dev/null, or throws for unsafe paths. */
    private static String normalisePath(String raw, int strip) {
        if (raw == null) return null;
        String path = raw.trim();
        if (path.isEmpty() || "/dev/null".equals(path)) return null;
        path = unquote(path);
        path = path.replace('\\', '/');
        if (strip > 0 && (path.startsWith("a/") || path.startsWith("b/"))) {
            path = path.substring(2);
        }
        while (path.startsWith("./")) path = path.substring(2);
        if (path.isEmpty()) throw new IllegalArgumentException("empty path in patch");
        if (path.startsWith("/") || path.matches("^[A-Za-z]:/.*")) {
            throw new IllegalArgumentException("absolute path in patch: " + path);
        }
        for (String segment : path.split("/")) {
            if ("..".equals(segment)) {
                throw new IllegalArgumentException("path traversal in patch: " + path);
            }
        }
        return path;
    }

    private static String firstPathToken(String rest) {
        String text = rest.stripLeading();
        if (text.startsWith("\"")) {
            List<String> tokens = splitGitTokens(text);
            return tokens.isEmpty() ? "" : tokens.get(0);
        }
        int tab = text.indexOf('\t');
        if (tab >= 0) text = text.substring(0, tab);
        int space = text.indexOf(' ');
        if (space >= 0) text = text.substring(0, space);
        return text;
    }

    /**
     * Splits git header tokens, honouring double quotes and C-style escapes.
     * Git quotes paths containing whitespace or non-ASCII characters.
     */
    private static List<String> splitGitTokens(String text) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (escaped) {
                current.append(switch (c) {
                    case 'n' -> '\n';
                    case 't' -> '\t';
                    case 'r' -> '\r';
                    case '"' -> '"';
                    case '\\' -> '\\';
                    default -> c;
                });
                escaped = false;
            } else if (c == '\\' && quoted) {
                escaped = true;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) tokens.add(current.toString());
        return tokens;
    }

    static String unquote(String value) {
        String text = value.trim();
        if (text.length() < 2 || text.charAt(0) != '"' || text.charAt(text.length() - 1) != '"') {
            return text;
        }
        List<String> tokens = splitGitTokens(text);
        return tokens.isEmpty() ? text : tokens.get(0);
    }

    /** Protected build/test-policy paths from the factory policy, with a safe default. */
    static List<String> protectedBuildPaths() {
        try {
            de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy policy =
                    de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy.load(
                            de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());
            return policy.testIntegrity().protectedBuildPaths();
        } catch (RuntimeException e) {
            return List.of("pom.xml", "**/pom.xml", "src/test/**/archunit/**");
        }
    }

    /** Returns {@code null} when the path is allowed by the hard policy. */
    static String hardPolicyViolation(String path, List<String> protectedBuildPaths) {
        String lower = path.toLowerCase(Locale.ROOT);
        String[] segments = lower.split("/");
        for (String segment : segments) {
            if (BLOCKED_DIRECTORIES.contains(segment)) {
                return "blocked policy directory: " + path;
            }
        }
        // Check protected build paths from FactoryPolicy (config-driven)
        if (matchesAnyProtectedBuildPath(protectedBuildPaths, path)) {
            return "blocked build file: " + path;
        }
        String fileName = segments.length == 0 ? lower : segments[segments.length - 1];
        if (BLOCKED_FILE_NAMES.contains(fileName)) {
            return "blocked policy file: " + path;
        }
        if (lower.startsWith("policy/") || lower.startsWith("policies/")
                || lower.contains("/resources/policy/") || lower.contains("/resources/policies/")) {
            return "blocked policy directory: " + path;
        }
        if ((hasSegment(segments, "policy") || hasSegment(segments, "policies"))
                && !isCodeFile(fileName)) {
            return "blocked policy directory: " + path;
        }
        if (isArchUnitTestPath(segments)) {
            return "blocked archunit test path: " + path;
        }
        if (lower.startsWith(".github/workflows/") || lower.startsWith(".gitlab/")) {
            return "blocked CI policy path: " + path;
        }
        return null;
    }

    /** Glob-Match like java.nio.file.FileSystem.getPathMatcher. */
    private static boolean matchesAnyProtectedBuildPath(List<String> globs, String path) {
        if (globs == null || globs.isEmpty()) return false;
        java.nio.file.Path candidate = java.nio.file.Path.of(path);
        for (String glob : globs) {
            if (glob == null || glob.isBlank()) continue;
            try {
                if (java.nio.file.FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(candidate)) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Invalid glob must not disable the guard.
            }
        }
        return false;
    }

    /**
     * Blocks {@code src/test/**}{@code /archunit/**} (the reward-hacking-relevant
     * test policy layer), independent of whether {@code archunit} is a direct
     * child of {@code src/test}.
     */
    private static boolean isArchUnitTestPath(String[] segments) {
        int src = indexOf(segments, "src", 0);
        if (src < 0) return false;
        int test = indexOf(segments, "test", src + 1);
        if (test < 0) return false;
        return indexOf(segments, "archunit", test + 1) >= 0;
    }

    private static int indexOf(String[] values, String needle, int from) {
        for (int i = Math.max(0, from); i < values.length; i++) {
            if (needle.equals(values[i])) return i;
        }
        return -1;
    }

    private static boolean hasSegment(String[] segments, String needle) {
        return indexOf(segments, needle, 0) >= 0;
    }

    private static boolean isCodeFile(String fileName) {
        return fileName.endsWith(".java") || fileName.endsWith(".kt")
                || fileName.endsWith(".groovy") || fileName.endsWith(".scala");
    }

    static boolean matchesAny(String path, List<String> allowlist) {
        for (String raw : allowlist) {
            if (raw == null || raw.isBlank()) continue;
            String pattern = raw.trim().replace('\\', '/');
            while (pattern.startsWith("./")) pattern = pattern.substring(2);
            if (pattern.endsWith("/")) {
                if (path.startsWith(pattern)) return true;
                continue;
            }
            if (!pattern.contains("*") && !pattern.contains("?")) {
                if (path.equals(pattern) || path.startsWith(pattern + "/")) return true;
                continue;
            }
            if (Pattern.compile(globToRegex(pattern)).matcher(path).matches()) return true;
        }
        return false;
    }

    private static String globToRegex(String glob) {
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    if (i + 2 < glob.length() && glob.charAt(i + 2) == '/') {
                        regex.append("(?:.*/)?");
                        i += 2;
                    } else {
                        regex.append(".*");
                        i++;
                    }
                } else {
                    regex.append("[^/]*");
                }
            } else if (c == '?') {
                regex.append('.');
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return regex.append('$').toString();
    }

    /**
     * Detects the number of leading path components git should strip. Git
     * diffs use {@code a/} + {@code b/} prefixes (-p1); plain unified diffs
     * often have no prefix (-p0).
     */
    static int detectStrip(String patch) {
        if (patch == null) return 1;
        for (String line : patch.split("\\R", -1)) {
            if (line.startsWith("diff --git ")) {
                List<String> tokens = splitGitTokens(line.substring("diff --git ".length()));
                if (tokens.size() >= 2) {
                    String left = tokens.get(0);
                    String right = tokens.get(1);
                    if (left.equals(right)) return 0;
                    if (left.startsWith("a/") || right.startsWith("b/")) return 1;
                }
                return 0;
            }
            if (line.startsWith("--- ") || line.startsWith("+++ ")) {
                String token = firstPathToken(line.substring(4));
                if (token.isBlank() || "/dev/null".equals(token)) continue;
                if (token.startsWith("a/") || token.startsWith("b/")) return 1;
                return 0;
            }
        }
        return 1;
    }

    /**
     * Runs git apply and returns {@code null} on success, or the captured output
     * on failure. The patch is written to stdin; no shell is involved.
     */
    private static String runGit(Path workspace, boolean check, String patch, int strip) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("apply");
        command.add("-p" + Math.max(0, strip));
        command.add("--whitespace=nowarn");
        if (check) command.add("--check");
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.directory(workspace.toFile());
            builder.redirectErrorStream(true);
            process = builder.start();
            process.getOutputStream().write(patch.getBytes(StandardCharsets.UTF_8));
            process.getOutputStream().close();
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "git apply timed out after " + GIT_TIMEOUT_SECONDS + "s";
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (process.exitValue() != 0) {
                return output.isEmpty()
                        ? "git apply " + (check ? "--check " : "") + "failed with exit code " + process.exitValue()
                        : output;
            }
            return null;
        } catch (IOException e) {
            if (process != null) process.destroyForcibly();
            return "cannot run git apply: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            return "git apply was interrupted";
        }
    }

    private static Result conflict(String details) {
        return new Result(Outcome.PATCH_CONFLICT, "CONFLICT", List.of(), List.of(), details);
    }
}
