package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
class EngineAddonStatusTest {

    @Inject
    Engine engine;

    @Test
    void reportsStorageAndToolRegistrationPath() {
        Map<String, Object> status = engine.addonStatus();

        assertThat(status).containsKeys("storage", "dbKind", "instanceMode",
                "memory", "decision", "provenance", "toolContributors");
        assertThat(status.get("instanceMode")).isEqualTo("single");
        assertThat((java.util.List<?>) status.get("toolContributors")).isNotEmpty();
    }
}
