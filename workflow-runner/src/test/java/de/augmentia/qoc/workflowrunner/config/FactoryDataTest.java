package de.augmentia.qoc.workflowrunner.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class FactoryDataTest {

    @Test
    void externalDirectoryWinsOverClasspath(@TempDir Path dir) throws Exception {
        Path policies = Files.createDirectories(dir.resolve("policies"));
        Files.writeString(policies.resolve("execution_policy.yaml"), "global_limits: {}", StandardCharsets.UTF_8);

        FactoryData data = FactoryData.of(dir);
        Optional<InputStream> in = data.open("policies", "execution_policy.yaml",
                "/policy/execution_policy.yaml");

        assertTrue(in.isPresent());
        try (InputStream stream = in.get()) {
            assertEquals("global_limits: {}", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void missingExternalFileFallsBackToClasspath(@TempDir Path dir) throws Exception {
        FactoryData data = FactoryData.of(dir);
        Optional<InputStream> in = data.open("policies", "execution_policy.yaml",
                "/policy/execution_policy.yaml");

        assertTrue(in.isPresent(), "classpath resource must be used as fallback");
        try (InputStream stream = in.get()) {
            assertFalse(new String(stream.readAllBytes(), StandardCharsets.UTF_8).isBlank());
        }
    }

    @Test
    void explicitPathWinsOverExternalDirectory(@TempDir Path dir) throws Exception {
        Path policies = Files.createDirectories(dir.resolve("policies"));
        Files.writeString(policies.resolve("execution_policy.yaml"), "external", StandardCharsets.UTF_8);
        Path explicit = dir.resolve("custom-policy.yaml");
        Files.writeString(explicit, "explicit", StandardCharsets.UTF_8);

        FactoryData data = FactoryData.of(dir);
        Optional<InputStream> in = data.open("policies", "execution_policy.yaml",
                "/policy/execution_policy.yaml", List.of(explicit));

        assertTrue(in.isPresent());
        try (InputStream stream = in.get()) {
            assertEquals("explicit", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void noSourceAtAllYieldsEmpty(@TempDir Path dir) {
        FactoryData data = FactoryData.of(dir);
        assertTrue(data.open("policies", "does-not-exist.yaml", null).isEmpty());
    }

    @Test
    void blankClasspathResourceIsTolerated(@TempDir Path dir) {
        FactoryData data = FactoryData.of(dir);
        assertTrue(data.open("policies", "missing.yaml", "  ").isEmpty());
    }

    @Test
    void classpathLookupAcceptsNameWithoutLeadingSlash() {
        assertTrue(FactoryData.openClasspath("policy/execution_policy.yaml").isPresent());
        assertTrue(FactoryData.openClasspath("/policy/execution_policy.yaml").isPresent());
    }

    @Test
    void dataDirDefaultsWhenUnconfigured() {
        String previous = System.getProperty(FactoryData.DATA_DIR_KEY);
        try {
            System.clearProperty(FactoryData.DATA_DIR_KEY);
            FactoryData data = FactoryData.fromConfig();
            if (System.getenv(FactoryData.DATA_DIR_ENV) == null) {
                assertEquals(Path.of("./factory-data"), data.dataDir());
            }
        } finally {
            if (previous != null) System.setProperty(FactoryData.DATA_DIR_KEY, previous);
        }
    }

    @Test
    void configuredDataDirIsUsed() {
        String previous = System.getProperty(FactoryData.DATA_DIR_KEY);
        try {
            System.setProperty(FactoryData.DATA_DIR_KEY, "/tmp/factory-data-test");
            assertEquals(Path.of("/tmp/factory-data-test"), FactoryData.fromConfig().dataDir());
        } finally {
            if (previous == null) System.clearProperty(FactoryData.DATA_DIR_KEY);
            else System.setProperty(FactoryData.DATA_DIR_KEY, previous);
        }
    }
}
