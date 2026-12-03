package de.augmentia.qoc.workflowrunner.factory.patch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangeSurfaceValidatorTest {

    @TempDir
    Path workspace;

    private Path foo;

    @BeforeEach
    void initGitRepository() throws Exception {
        git(workspace, "init", "-q");
        git(workspace, "config", "user.email", "test@example.com");
        git(workspace, "config", "user.name", "Test");
        foo = workspace.resolve("src/main/java/com/example/Foo.java");
        Files.createDirectories(foo.getParent());
        Files.writeString(foo, "package com.example;\n\nclass Foo {}\n");
        git(workspace, "add", ".");
        git(workspace, "commit", "-qm", "initial");
    }

    @Test
    void acceptsAValidReportedChange() throws Exception {
        Files.writeString(foo, "package com.example;\n\nclass Foo { void bar() {} }\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of(
                "changed_files", List.of("src/main/java/com/example/Foo.java"),
                "changed_symbols", List.of(Map.of(
                        "fqn", "com.example.Foo",
                        "signature", "void bar()",
                        "change_type", "EXTEND",
                        "file", "src/main/java/com/example/Foo.java",
                        "line", 3)),
                "target_packages", List.of("com.example")));

        assertTrue(result.valid(), () -> result.errors().toString());
        assertTrue(result.actualChangedFiles().contains("src/main/java/com/example/Foo.java"));
    }

    @Test
    void rejectsProtectedTestPath() throws Exception {
        Path test = workspace.resolve("src/test/java/com/example/FooTest.java");
        Files.createDirectories(test.getParent());
        Files.writeString(test, "package com.example;\n\nclass FooTest {}\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of(
                "target_packages", List.of("com.example")));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("blocked protected path")),
                () -> result.errors().toString());
    }

    @Test
    void rejectsReportedButUnchangedFile() throws Exception {
        Files.writeString(foo, "package com.example;\n\nclass Foo { int x; }\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of(
                "changed_files", List.of("src/main/java/com/example/Other.java"),
                "target_packages", List.of("com.example")));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("reported changed file was not modified")),
                () -> result.errors().toString());
    }

    @Test
    void warnsAboutUnreportedChangedFile() throws Exception {
        Files.writeString(foo, "package com.example;\n\nclass Foo { int x; }\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of());

        assertTrue(result.valid(), () -> result.errors().toString());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("did not report changed_files")),
                () -> result.warnings().toString());
    }

    @Test
    void rejectsPathOutsideTargetPackages() throws Exception {
        Path other = workspace.resolve("src/main/java/com/other/Other.java");
        Files.createDirectories(other.getParent());
        Files.writeString(other, "package com.other;\n\nclass Other {}\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of(
                "target_packages", List.of("com.example")));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("outside target_packages")),
                () -> result.errors().toString());
    }

    @Test
    void rejectsInvalidChangeType() throws Exception {
        Files.writeString(foo, "package com.example;\n\nclass Foo { int x; }\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of(
                "changed_files", List.of("src/main/java/com/example/Foo.java"),
                "changed_symbols", List.of(Map.of(
                        "fqn", "com.example.Foo",
                        "signature", "int x",
                        "change_type", "CHANGE",
                        "file", "src/main/java/com/example/Foo.java")),
                "target_packages", List.of("com.example")));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("change_type is invalid")),
                () -> result.errors().toString());
    }

    @Test
    void rejectsRunWithoutWorkspaceChanges() {
        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of());

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("no workspace changes")),
                () -> result.errors().toString());
    }

    @Test
    void acceptsPathAllowlist() throws Exception {
        Files.writeString(foo, "package com.example;\n\nclass Foo { int x; }\n");

        ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(workspace, Map.of(
                "path_allowlist", List.of("src/main/java/com/example/**")));

        assertTrue(result.valid(), () -> result.errors().toString());
    }

    @Test
    void rejectsNonGitWorkspace() throws Exception {
        Path plain = Files.createTempDirectory("qoc-non-git-");
        try {
            ChangeSurfaceValidator.Result result = new ChangeSurfaceValidator().validate(plain, Map.of());

            assertFalse(result.valid());
            assertTrue(result.errors().stream().anyMatch(e -> e.contains("git status failed")
                            || e.contains("cannot read git status")),
                    () -> result.errors().toString());
        } finally {
            try (var paths = Files.walk(plain)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                        // best-effort cleanup
                    }
                });
            }
        }
    }

    private static void git(Path directory, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("-C");
        command.add(directory.toString());
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("git timed out: " + command);
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException("git failed: " + command + "\n" + output);
        }
    }
}
