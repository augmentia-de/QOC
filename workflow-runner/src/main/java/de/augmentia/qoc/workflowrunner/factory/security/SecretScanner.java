package de.augmentia.qoc.workflowrunner.factory.security;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Deterministic secret scanner: regex patterns plus a Shannon-entropy check
 * for high-entropy strings. Findings never include the full secret; only a
 * redacted preview is returned.
 */
public final class SecretScanner {

    private SecretScanner() {}

    public record Finding(String path, int line, String type, String preview) {}

    private static final Pattern AWS_ACCESS_KEY = Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b");
    private static final Pattern AWS_SECRET = Pattern.compile("(?i)aws_secret_access_key\\s*[=:]\\s*['\"]?([A-Za-z0-9/+=]{40})");
    private static final Pattern GITHUB_TOKEN = Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b");
    private static final Pattern GENERIC_SECRET = Pattern.compile(
            "(?i)(?:api[_-]?key|secret|token|password|passwd|pwd)\\s*[=:]\\s*['\"]([A-Za-z0-9_\\-]{16,})['\"]");
    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----");

    private static final List<String> PLACEHOLDER_MARKERS = List.of(
            "example", "changeme", "your-", "your_", "xxx", "placeholder",
            "dummy", "test", "sample", "TODO");

    public static List<Finding> scan(Path workspace, List<String> relativeRoots) {
        List<Finding> findings = new ArrayList<>();
        if (workspace == null || !Files.isDirectory(workspace)) return findings;
        List<String> roots = (relativeRoots == null || relativeRoots.isEmpty())
                ? List.of("src", ".") : relativeRoots;
        for (String root : roots) {
            Path start = (root == null || root.isBlank()) ? workspace : workspace.resolve(root).normalize();
            if (!start.startsWith(workspace)) start = workspace;
            if (Files.isRegularFile(start)) {
                scanFile(workspace, start, findings);
                continue;
            }
            if (!Files.isDirectory(start)) continue;
            try (var stream = Files.walk(start)) {
                stream.filter(Files::isRegularFile).forEach(file -> scanFile(workspace, file, findings));
            } catch (Exception e) {
                // unreadable root -> skip
            }
        }
        return findings;
    }

    private static void scanFile(Path workspace, Path file, List<Finding> findings) {
        if (!Files.isRegularFile(file)) return;
        String relative = workspace.relativize(file).toString().replace('\\', '/');
        if (isBinary(relative)) return;
        if (relative.startsWith(".git/") || relative.contains("/target/") || relative.contains("/build/")
                || relative.contains("/node_modules/")) return;
        long size;
        try {
            size = Files.size(file);
        } catch (Exception e) {
            return;
        }
        if (size > 1_000_000) return;
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (Exception e) {
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (AWS_ACCESS_KEY.matcher(line).find()) {
                findings.add(new Finding(relative, i + 1, "aws_access_key", redact(matchOf(AWS_ACCESS_KEY, line))));
            }
            if (AWS_SECRET.matcher(line).find()) {
                findings.add(new Finding(relative, i + 1, "aws_secret_access_key", "[REDACTED]"));
            }
            if (GITHUB_TOKEN.matcher(line).find()) {
                findings.add(new Finding(relative, i + 1, "github_token", redact(matchOf(GITHUB_TOKEN, line))));
            }
            var generic = GENERIC_SECRET.matcher(line);
            while (generic.find()) {
                String value = generic.group(1);
                if (isPlaceholder(value)) continue;
                findings.add(new Finding(relative, i + 1, "generic_secret", redact(value)));
            }
            if (PRIVATE_KEY.matcher(line).find()) {
                findings.add(new Finding(relative, i + 1, "private_key", "[PRIVATE KEY]"));
            }
            // High-entropy scan: look for quoted strings of length >= 20.
            var quote = Pattern.compile("['\"]([A-Za-z0-9_+/\\-=]{20,})['\"]").matcher(line);
            while (quote.find()) {
                String value = quote.group(1);
                if (isPlaceholder(value)) continue;
                if (AWS_ACCESS_KEY.matcher(value).matches()) continue;
                if (entropy(value) >= 4.5 && hasMixedClasses(value)) {
                    findings.add(new Finding(relative, i + 1, "high_entropy_string", redact(value)));
                }
            }
        }
    }

    private static String matchOf(Pattern pattern, String line) {
        var m = pattern.matcher(line);
        return m.find() ? m.group(0) : "";
    }

    private static boolean isBinary(String relative) {
        String lower = relative.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".class") || lower.endsWith(".jar")
                || lower.endsWith(".pdf") || lower.endsWith(".zip") || lower.endsWith(".gz")
                || lower.endsWith(".exe") || lower.endsWith(".dll") || lower.endsWith(".so");
    }

    private static boolean isPlaceholder(String value) {
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        for (String marker : PLACEHOLDER_MARKERS) {
            if (lower.contains(marker)) return true;
        }
        // all same character
        if (value.chars().distinct().count() <= 2) return true;
        return false;
    }

    private static double entropy(String s) {
        int[] counts = new int[256];
        for (int i = 0; i < s.length(); i++) counts[s.charAt(i)]++;
        double entropy = 0.0;
        double len = s.length();
        for (int c : counts) {
            if (c == 0) continue;
            double p = c / len;
            entropy -= p * (Math.log(p) / Math.log(2));
        }
        return entropy;
    }

    private static boolean hasMixedClasses(String s) {
        boolean upper = false, lower = false, digit = false, special = false;
        for (char c : s.toCharArray()) {
            if (Character.isUpperCase(c)) upper = true;
            else if (Character.isLowerCase(c)) lower = true;
            else if (Character.isDigit(c)) digit = true;
            else special = true;
        }
        int classes = (upper ? 1 : 0) + (lower ? 1 : 0) + (digit ? 1 : 0) + (special ? 1 : 0);
        return classes >= 3;
    }

    private static String redact(String value) {
        if (value == null || value.length() <= 8) return "[REDACTED]";
        return value.substring(0, 4) + "..." + value.substring(value.length() - 4);
    }
}