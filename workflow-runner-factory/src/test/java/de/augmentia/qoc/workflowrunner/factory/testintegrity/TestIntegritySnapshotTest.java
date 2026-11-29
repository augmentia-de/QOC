package de.augmentia.qoc.workflowrunner.factory.testintegrity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TestIntegritySnapshotTest {

    @TempDir
    Path workspace;

    @Test
    void hashesTestsCountsAnnotationsAndExtractsExcludes() throws Exception {
        Path test = workspace.resolve("src/test/java/demo/ExampleTest.java");
        Files.createDirectories(test.getParent());
        Files.writeString(test, """
                package demo;

                import org.junit.jupiter.api.Disabled;
                import org.junit.jupiter.api.Ignore;
                import org.junit.jupiter.api.ParameterizedTest;
                import org.junit.jupiter.api.Test;

                class ExampleTest {
                    // @Test in a comment must not count
                    String noise = "@Test @Disabled";
                    @Test void one() {}
                    @ParameterizedTest void two() {}
                    @Disabled @Test void disabled() {}
                    @Ignore @Test void ignored() {}
                }
                """);
        Path fixture = workspace.resolve("src/test/resources/fixture.txt");
        Files.createDirectories(fixture.getParent());
        Files.writeString(fixture, "fixture\n");

        Files.writeString(workspace.resolve("pom.xml"), """
                <project>
                  <build><plugins>
                    <plugin>
                      <artifactId>maven-surefire-plugin</artifactId>
                      <configuration>
                        <excludes>
                          <exclude>**/SlowTest.java</exclude>
                        </excludes>
                      </configuration>
                    </plugin>
                    <plugin>
                      <artifactId>maven-failsafe-plugin</artifactId>
                      <configuration>
                        <excludes>
                          <exclude>**/*IT.java</exclude>
                        </excludes>
                      </configuration>
                    </plugin>
                  </plugins></build>
                </project>
                """);
        Files.writeString(workspace.resolve("build.gradle.kts"), """
                tasks.withType<Test> {
                    exclude("**/GeneratedTest.kt")
                }
                """);

        TestIntegritySnapshot.Result result =
                new TestIntegritySnapshot().snapshot(workspace, List.of("src/test"));

        TestIntegritySnapshot.Baseline baseline = result.baseline();
        assertEquals("SNAPSHOT_CREATED", baseline.outcome());
        assertEquals(2, baseline.testFileHashes().size());
        assertTrue(baseline.testFileHashes().stream()
                .anyMatch(file -> file.path().equals("src/test/java/demo/ExampleTest.java")));
        assertEquals(64, baseline.aggregateSha256().length());
        assertEquals(4, baseline.activeTestCount());
        assertEquals(2, baseline.existingDisabledCount());
        assertEquals(3, baseline.buildTestExcludes().size());
        assertTrue(baseline.buildTestExcludes().stream()
                .anyMatch(exclude -> exclude.pattern().equals("**/SlowTest.java")));
        assertTrue(baseline.buildTestExcludes().stream()
                .anyMatch(exclude -> exclude.pattern().equals("**/*IT.java")));
        assertTrue(baseline.buildTestExcludes().stream()
                .anyMatch(exclude -> exclude.pattern().equals("**/GeneratedTest.kt")));
        assertTrue(Files.isRegularFile(workspace.resolve(TestIntegritySnapshot.DEFAULT_BASELINE_FILE)));
        assertTrue(Files.readString(workspace.resolve(TestIntegritySnapshot.DEFAULT_BASELINE_FILE))
                .contains("\"outcome\": \"SNAPSHOT_CREATED\""));
    }

    @Test
    void isDeterministicForSameWorkspace() throws Exception {
        Path test = workspace.resolve("src/test/java/demo/StableTest.java");
        Files.createDirectories(test.getParent());
        Files.writeString(test, "class StableTest { @Test void a() {} }\n");

        TestIntegritySnapshot snapshot = new TestIntegritySnapshot();
        TestIntegritySnapshot.Baseline first = snapshot.snapshot(workspace, List.of("src/test")).baseline();
        TestIntegritySnapshot.Baseline second = snapshot.snapshot(workspace, List.of("src/test")).baseline();

        assertEquals(first.aggregateSha256(), second.aggregateSha256());
        assertEquals(first.baselineId(), second.baselineId());
        assertEquals(first.testFileHashes(), second.testFileHashes());
    }

    @Test
    void rejectsSourceSetEscapingWorkspace() {
        assertThrows(IllegalArgumentException.class,
                () -> new TestIntegritySnapshot().snapshot(workspace, List.of("../outside")));
    }
}
