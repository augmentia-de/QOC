package de.augmentia.qoc.host.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EngineEnvironmentPostProcessorTest {

    @Test
    void mapsEngineEnvironmentVariablesToEngineProperties() {
        Map<String, Object> mapped = EngineEnvironmentPostProcessor.map(Map.of(
                "ENGINE_WORKSPACE", "/work",
                "ENGINE_MEMORY_ENABLED", "true",
                "ENGINE_A2A_SERVER_ENABLED", "true",
                "PATH", "/bin"));

        assertThat(mapped)
                .containsEntry("engine.workspace", "/work")
                .containsEntry("engine.memory.enabled", "true")
                .containsEntry("engine.a2a.server.enabled", "true")
                .doesNotContainKey("path");
    }

    @Test
    void ignoresNonEngineVariables() {
        assertThat(EngineEnvironmentPostProcessor.map(Map.of("HOME", "/home"))).isEmpty();
    }
}
