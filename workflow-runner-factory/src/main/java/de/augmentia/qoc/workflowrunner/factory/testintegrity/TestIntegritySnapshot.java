package de.augmentia.qoc.workflowrunner.factory.testintegrity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Creates a deterministic, replayable baseline of the test sources and test
 * build configuration. The baseline is the reference for the later
 * reward-hacking gate: test file hashes, build excludes, and the number of
 * active vs. disabled tests.
 */
public final class TestIntegritySnapshot {

    public static final String DEFAULT_BASELINE_FILE = "test_integrity_baseline.json";

    /** One hashed file under the configured test source set(s). */
    public record FileHash(String path, String sha256) {}

    /** One test exclude extracted from a build file. */
    public record BuildExclude(String buildFile, String pattern) {}

    /** Serialisable baseline (matches the factory handoff schema). */
    public record Baseline(
            String outcome,
            String baselineId,
            String aggregateSha256,
            List<FileHash> testFileHashes,
            List<BuildExclude> buildTestExcludes,
            int activeTestCount,
            int existingDisabledCount
    ) {
        public Baseline {
            outcome = outcome == null ? "SNAPSHOT_CREATED" : outcome;
            baselineId = baselineId == null ? "" : baselineId;
            aggregateSha256 = aggregateSha256 == null ? "" : aggregateSha256;
            testFileHashes = testFileHashes == null ? List.of() : List.copyOf(testFileHashes);
            buildTestExcludes = buildTestExcludes == null ? List.of() : List.copyOf(buildTestExcludes);
        }
    }

    /** Result with the baseline and the file it was written to. */
    public record Result(Baseline baseline, Path baselineFile) {}

    private static final Pattern TEST_ANNOTATION =
            Pattern.compile("@(?:[A-Za-z_$][\\w$]*\\.)*Test\\b");
    private static final Pattern PARAMETERIZED_ANNOTATION =
            Pattern.compile("@(?:[A-Za-z_$][\\w$]*\\.)*ParameterizedTest\\b");
    private static final Pattern DISABLED_ANNOTATION =
            Pattern.compile("@(?:[A-Za-z_$][\\w$]*\\.)*Disabled\\b");
    private static final Pattern IGNORE_ANNOTATION =
            Pattern.compile("@(?:[A-Za-z_$][\\w$]*\\.)*Ignore\\b");
    private static final Pattern JAVA_NOISE =
            Pattern.compile("/\\*.*?\\*/|//[^\\n]*|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'",
                    Pattern.DOTALL);

    private static final Pattern POM_PLUGIN =
            Pattern.compile("<plugin\\b[^>]*>(.*?)</plugin>", Pattern.DOTALL);
    private static final Pattern POM_EXCLUDES =
            Pattern.compile("<excludes\\b[^>]*>(.*?)</excludes>", Pattern.DOTALL);
    private static final Pattern POM_EXCLUDE =
            Pattern.compile("<exclude\\b[^>]*>\\s*([^<]+?)\\s*</exclude>", Pattern.DOTALL);
    private static final Pattern POM_EXCLUDED_GROUPS =
            Pattern.compile("<excludedGroups\\b[^>]*>\\s*([^<]+?)\\s*</excludedGroups>", Pattern.DOTALL);

    private static final Pattern GRADLE_TEST_BLOCK = Pattern.compile(
            "(?i)(?:\\btest\\s*\\{|withType\\s*<\\s*Test\\s*>\\s*(?:\\(\\s*\\)\\s*)?"
                    + "(?:\\.configureEach\\s*)?\\{|"
                    + "tasks\\.withType\\(\\s*Test(?:\\.class)?\\s*\\)\\s*\\{|"
                    + "named\\s*\\(\\s*['\"]test['\"]\\s*\\)\\s*\\{)");
    private static final Pattern GRADLE_EXCLUDE = Pattern.compile(
            "\\bexclude\\s*(?:\\(\\s*)?['\"]([^'\"]+)['\"]");
    private static final Pattern GRADLE_EXCLUDE_TAGS = Pattern.compile(
            "\\bexcludeTags\\s*(?:\\(\\s*)?['\"]([^'\"]+)['\"]");

    /** Creates the baseline in {@code <workspace>/test_integrity_baseline.json}. */
    public Result snapshot(Path workspace) {
        return snapshot(workspace, List.of());
    }

    /** Creates the baseline in {@code <workspace>/test_integrity_baseline.json}. */
    public Result snapshot(Path workspace, List<String> testSourceSets) {
        return snapshot(workspace, testSourceSets, Path.of(DEFAULT_BASELINE_FILE));
    }

    /** Convenience view for callers that only need the baseline record. */
    public Baseline capture(Path workspace, List<String> testSourceSets) {
        return snapshot(workspace, testSourceSets).baseline();
    }

    public Result snapshot(Path workspace, List<String> testSourceSets, Path outputFile) {
        if (workspace == null) throw new IllegalArgumentException("workspace_path is required");
        Path root = workspace.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("workspace_path is not a directory: " + root);
        }

        List<String> sourceSets = new ArrayList<>();
        if (testSourceSets == null || testSourceSets.isEmpty()) {
            sourceSets.add("src/test");
        } else {
            for (String sourceSet : testSourceSets) {
                if (sourceSet != null && !sourceSet.isBlank()) sourceSets.add(sourceSet.trim());
            }
            if (sourceSets.isEmpty()) sourceSets.add("src/test");
        }

        List<Path> files = new ArrayList<>();
        for (String sourceSet : sourceSets) {
            Path dir = resolveInside(root, sourceSet);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> stream = Files.walk(dir)) {
                stream.filter(Files::isRegularFile).forEach(files::add);
            } catch (IOException e) {
                throw new IllegalStateException("cannot walk test source set " + sourceSet + ": " + e.getMessage(), e);
            }
        }
        files.sort(Comparator.comparing(path -> relative(root, path)));

        List<FileHash> hashes = new ArrayList<>();
        int activeTests = 0;
        int disabledTests = 0;
        for (Path file : files) {
            String relative = relative(root, file);
            byte[] bytes;
            try {
                bytes = Files.readAllBytes(file);
            } catch (IOException e) {
                throw new IllegalStateException("cannot read test file " + relative + ": " + e.getMessage(), e);
            }
            hashes.add(new FileHash(relative, sha256(bytes)));
            if (relative.toLowerCase(Locale.ROOT).endsWith(".java")) {
                String source = new String(bytes, StandardCharsets.UTF_8);
                source = JAVA_NOISE.matcher(source).replaceAll(" ");
                activeTests += count(TEST_ANNOTATION, source);
                activeTests += count(PARAMETERIZED_ANNOTATION, source);
                disabledTests += count(DISABLED_ANNOTATION, source);
                disabledTests += count(IGNORE_ANNOTATION, source);
            }
        }

        String aggregate = aggregateHash(hashes);
        List<BuildExclude> excludes = extractBuildExcludes(root);
        String baselineId = "baseline-" + aggregate.substring(0, Math.min(16, aggregate.length()));
        Baseline baseline = new Baseline("SNAPSHOT_CREATED", baselineId, aggregate,
                hashes, excludes, activeTests, disabledTests);

        Path target = outputFile == null || outputFile.toString().isBlank()
                ? root.resolve(DEFAULT_BASELINE_FILE) : outputFile;
        if (!target.isAbsolute()) target = root.resolve(target);
        target = target.normalize();
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            Files.writeString(target, toJson(baseline), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot write baseline " + target + ": " + e.getMessage(), e);
        }
        return new Result(baseline, target);
    }

    private static Path resolveInside(Path root, String sourceSet) {
        Path path = Path.of(sourceSet);
        Path resolved = path.isAbsolute() ? path.normalize() : root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("test source set escapes workspace: " + sourceSet);
        }
        return resolved;
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static int count(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) count++;
        return count;
    }

    private static String aggregateHash(List<FileHash> hashes) {
        MessageDigest digest = sha256Digest();
        for (FileHash file : hashes) {
            digest.update(file.path().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(file.sha256().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256(byte[] bytes) {
        return HexFormat.of().formatHex(sha256Digest().digest(bytes));
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM", e);
        }
    }

    // ------------------------------------------------------------------
    // Build-file excludes
    // ------------------------------------------------------------------

    private static List<BuildExclude> extractBuildExcludes(Path root) {
        Set<BuildExclude> excludes = new LinkedHashSet<>();
        Path pom = root.resolve("pom.xml");
        if (Files.isRegularFile(pom)) {
            String text = read(pom);
            Matcher plugin = POM_PLUGIN.matcher(text);
            while (plugin.find()) {
                String block = plugin.group(1);
                if (!block.contains("maven-surefire-plugin") && !block.contains("maven-failsafe-plugin")) {
                    continue;
                }
                Matcher excludesBlock = POM_EXCLUDES.matcher(block);
                while (excludesBlock.find()) {
                    Matcher exclude = POM_EXCLUDE.matcher(excludesBlock.group(1));
                    while (exclude.find()) {
                        excludes.add(new BuildExclude("pom.xml", exclude.group(1).trim()));
                    }
                }
                Matcher groups = POM_EXCLUDED_GROUPS.matcher(block);
                while (groups.find()) {
                    for (String tag : groups.group(1).split(",")) {
                        if (!tag.isBlank()) excludes.add(new BuildExclude("pom.xml", tag.trim()));
                    }
                }
            }
        }
        for (String name : List.of("build.gradle", "build.gradle.kts")) {
            Path gradle = root.resolve(name);
            if (!Files.isRegularFile(gradle)) continue;
            String text = read(gradle);
            Matcher blockStart = GRADLE_TEST_BLOCK.matcher(text);
            while (blockStart.find()) {
                int end = matchingBrace(text, blockStart.end() - 1);
                if (end < 0) continue;
                String block = text.substring(blockStart.end(), end);
                Matcher exclude = GRADLE_EXCLUDE.matcher(block);
                while (exclude.find()) {
                    excludes.add(new BuildExclude(name, exclude.group(1).trim()));
                }
                Matcher tags = GRADLE_EXCLUDE_TAGS.matcher(block);
                while (tags.find()) {
                    for (String tag : tags.group(1).split(",")) {
                        if (!tag.isBlank()) excludes.add(new BuildExclude(name, tag.trim()));
                    }
                }
            }
        }
        List<BuildExclude> ordered = new ArrayList<>(excludes);
        ordered.sort(Comparator.comparing(BuildExclude::buildFile).thenComparing(BuildExclude::pattern));
        return ordered;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    /**
     * Finds the closing brace for an opening brace, ignoring braces in strings
     * and comments. Returns -1 when the block is unbalanced.
     */
    private static int matchingBrace(String text, int openIndex) {
        int depth = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        boolean string = false;
        char quote = 0;
        boolean escaped = false;
        for (int i = openIndex; i < text.length(); i++) {
            char c = text.charAt(i);
            char next = i + 1 < text.length() ? text.charAt(i + 1) : 0;
            if (lineComment) {
                if (c == '\n') lineComment = false;
                continue;
            }
            if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    i++;
                }
                continue;
            }
            if (string) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == quote) {
                    string = false;
                }
                continue;
            }
            if (c == '/' && next == '/') {
                lineComment = true;
                i++;
            } else if (c == '/' && next == '*') {
                blockComment = true;
                i++;
            } else if (c == '\'' || c == '"') {
                string = true;
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    /** Serialises the baseline in a stable field order without extra dependencies. */
    public static String toJson(Baseline baseline) {
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        field(json, 1, "outcome", baseline.outcome(), true);
        field(json, 1, "baseline_id", baseline.baselineId(), true);
        field(json, 1, "aggregate_test_sha256", baseline.aggregateSha256(), true);
        json.append("  \"test_file_hashes\": [");
        if (baseline.testFileHashes().isEmpty()) {
            json.append("],\n");
        } else {
            json.append('\n');
            for (int i = 0; i < baseline.testFileHashes().size(); i++) {
                FileHash file = baseline.testFileHashes().get(i);
                json.append("    {\n");
                field(json, 3, "path", file.path(), true);
                field(json, 3, "sha256", file.sha256(), false);
                json.append("    }");
                json.append(i + 1 < baseline.testFileHashes().size() ? ",\n" : "\n");
            }
            json.append("  ],\n");
        }
        json.append("  \"build_test_excludes\": [");
        if (baseline.buildTestExcludes().isEmpty()) {
            json.append("],\n");
        } else {
            json.append('\n');
            for (int i = 0; i < baseline.buildTestExcludes().size(); i++) {
                BuildExclude exclude = baseline.buildTestExcludes().get(i);
                json.append("    {\n");
                field(json, 3, "build_file", exclude.buildFile(), true);
                field(json, 3, "pattern", exclude.pattern(), false);
                json.append("    }");
                json.append(i + 1 < baseline.buildTestExcludes().size() ? ",\n" : "\n");
            }
            json.append("  ],\n");
        }
        field(json, 1, "active_test_count", String.valueOf(baseline.activeTestCount()), true);
        field(json, 1, "existing_disabled_count", String.valueOf(baseline.existingDisabledCount()), false);
        json.append("}\n");
        return json.toString();
    }

    private static void field(StringBuilder json, int indent, String name, String value, boolean comma) {
        json.append("  ".repeat(indent)).append('"').append(escape(name)).append("\": ");
        if (value == null) json.append("null");
        else if (isNumber(name)) json.append(value);
        else json.append('"').append(escape(value)).append('"');
        if (comma) json.append(',');
        json.append('\n');
    }

    private static boolean isNumber(String name) {
        return name.endsWith("_count");
    }

    private static String escape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.toString();
    }
}
