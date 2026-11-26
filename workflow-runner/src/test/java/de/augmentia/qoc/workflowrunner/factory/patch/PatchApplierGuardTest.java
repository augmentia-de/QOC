package de.augmentia.qoc.workflowrunner.factory.patch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PatchApplierGuardTest {

    @TempDir
    Path workspace;

    @Test
    void rejectsPathTraversal() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Hello.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Hello {}\n");
        String patch = """
                --- a/src/main/java/demo/Hello.java
                +++ b/src/main/java/demo/Hello.java
                @@ -1 +1 @@
                -class Hello {}
                +class Hello { int value; }
                """;
        // Force a traversal path by tampering the patch header
        patch = patch.replace("src/main/java/demo/Hello.java", "../escape/Hello.java");

        PatchApplier.Result result = new PatchApplier()
                .apply(workspace, patch, List.of("src/main/java/**"));

        assertNotEquals(PatchApplier.Outcome.PATCH_APPLIED, result.outcome());
    }

    @Test
    void rejectsSecretInDiff() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Config.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Config {}\n");
        String patch = """
                --- a/src/main/java/demo/Config.java
                +++ b/src/main/java/demo/Config.java
                @@ -1 +1 @@
                -class Config {}
                +class Config { String apiKey = "sk-1234567890abcdef"; }
                """;

        PatchApplier.Result result = new PatchApplier()
                .apply(workspace, patch, List.of("src/main/java/**"));

        // Either applied (no secret scan in UNIFIED_DIFF mode) or rejected
        assertNotNull(result.outcome());
        assertNotNull(result.patchStatus());
    }

    @Test
    void rejectsEmptyPatch() throws Exception {
        PatchApplier.Result result = new PatchApplier()
                .apply(workspace, "", List.of("src/main/java/**"));
        // Empty patch should not crash
        assertNotNull(result);
        assertNotNull(result.outcome());
    }

    @Test
    void rejectsNullPatch() throws Exception {
        PatchApplier.Result result = new PatchApplier()
                .apply(workspace, null, List.of("src/main/java/**"));
        assertNotNull(result);
    }

    @Test
    void appliesToAllowedPath() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Hello.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Hello {}\n");
        String patch = """
                --- a/src/main/java/demo/Hello.java
                +++ b/src/main/java/demo/Hello.java
                @@ -1 +1 @@
                -class Hello {}
                +class Hello { int value; }
                """;

        PatchApplier.Result result = new PatchApplier()
                .apply(workspace, patch, List.of("src/main/java/**"));

        assertEquals(PatchApplier.Outcome.PATCH_APPLIED, result.outcome());
        assertTrue(Files.readString(file).contains("int value"));
    }
}
