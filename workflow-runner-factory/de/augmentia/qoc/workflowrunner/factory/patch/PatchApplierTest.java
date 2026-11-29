package de.augmentia.qoc.workflowrunner.factory.patch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PatchApplierTest {

    @TempDir
    Path workspace;

    @Test
    void appliesPatchToAllowedJavaFile() throws Exception {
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
        assertEquals("APPLIED", result.patchStatus());
        assertEquals(List.of("src/main/java/demo/Hello.java"), result.appliedFiles());
        assertTrue(Files.readString(file).contains("int value"));
    }

    @Test
    void rejectsPomXmlBeforeGitRuns() throws Exception {
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(pom, "<project/>\n");
        String patch = """
                --- a/pom.xml
                +++ b/pom.xml
                @@ -1 +1 @@
                -<project/>
                +<project><modelVersion>4.0.0</modelVersion></project>
                """;

        PatchApplier.Result result = new PatchApplier().apply(workspace, patch, List.of());

        assertEquals(PatchApplier.Outcome.PATH_POLICY_VIOLATION, result.outcome());
        assertEquals("REJECTED_PATH_POLICY", result.patchStatus());
        assertEquals(List.of("pom.xml"), result.violatedPaths());
        assertEquals("<project/>\n", Files.readString(pom));
    }

    @Test
    void rejectsArchUnitTestSurface() throws Exception {
        Path file = workspace.resolve("src/test/java/demo/archunit/ArchitectureTest.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class ArchitectureTest {}\n");
        String patch = """
                --- a/src/test/java/demo/archunit/ArchitectureTest.java
                +++ b/src/test/java/demo/archunit/ArchitectureTest.java
                @@ -1 +1 @@
                -class ArchitectureTest {}
                +class ArchitectureTest { /* weakened */ }
                """;

        PatchApplier.Result result = new PatchApplier().apply(workspace, patch, List.of());

        assertEquals(PatchApplier.Outcome.PATH_POLICY_VIOLATION, result.outcome());
        assertTrue(result.violatedPaths().contains("src/test/java/demo/archunit/ArchitectureTest.java"));
        assertEquals("class ArchitectureTest {}\n", Files.readString(file));
    }

    @Test
    void rejectsPathOutsideAllowlist() throws Exception {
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
                .apply(workspace, patch, List.of("src/main/java/other/**"));

        assertEquals(PatchApplier.Outcome.PATH_POLICY_VIOLATION, result.outcome());
        assertEquals("class Hello {}\n", Files.readString(file));
    }

    @Test
    void returnsConflictForNonMatchingPatch() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Hello.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Hello {}\n");
        String patch = """
                --- a/src/main/java/demo/Hello.java
                +++ b/src/main/java/demo/Hello.java
                @@ -1 +1 @@
                -class Other {}
                +class Hello { int value; }
                """;

        PatchApplier.Result result = new PatchApplier().apply(workspace, patch, List.of());

        assertEquals(PatchApplier.Outcome.PATCH_CONFLICT, result.outcome());
        assertEquals("CONFLICT", result.patchStatus());
        assertFalse(result.conflictDetails() == null || result.conflictDetails().isBlank());
        assertEquals("class Hello {}\n", Files.readString(file));
    }

    @Test
    void appliesNoPrefixPlainUnifiedDiff() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Hello.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Hello {}\n");
        String patch = """
                --- src/main/java/demo/Hello.java
                +++ src/main/java/demo/Hello.java
                @@ -1 +1 @@
                -class Hello {}
                +class Hello { int value; }
                """;

        PatchApplier.Result result = new PatchApplier().apply(workspace, patch);

        assertEquals(PatchApplier.Outcome.PATCH_APPLIED, result.outcome());
        assertTrue(Files.readString(file).contains("int value"));
    }

    @Test
    void appliesNewFileWithDevNullHeader() throws Exception {
        String patch = """
                --- /dev/null
                +++ b/src/main/java/demo/New.java
                @@ -0,0 +1 @@
                +class New {}
                """;

        PatchApplier.Result result = new PatchApplier().apply(workspace, patch);

        assertEquals(PatchApplier.Outcome.PATCH_APPLIED, result.outcome());
        assertTrue(Files.readString(workspace.resolve("src/main/java/demo/New.java"))
                .contains("class New"));
    }

    @Test
    void extractedPathsDoNotTreatHunkContentAsFileHeaders() {
        String patch = """
                --- a/src/Foo.java
                +++ b/src/Foo.java
                @@ -1,3 +1,3 @@
                -class Foo { String s = "--- not a header"; }
                +class Foo { String s = "+++ not a header"; }
                """;

        assertEquals(List.of("src/Foo.java"), PatchApplier.touchedPaths(patch));
    }
}
