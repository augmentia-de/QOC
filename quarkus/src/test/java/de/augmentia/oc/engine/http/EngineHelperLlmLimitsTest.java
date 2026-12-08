package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@QuarkusTest
class EngineHelperLlmLimitsTest {

    @Inject
    Engine engine;

    @Test
    void rejectsOversizedPromptsBeforeCallingTheProvider() {
        assertThatThrownBy(() -> engine.generateText("x".repeat(200_000)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("helper LLM limit");
    }

    @Test
    void blankPromptIsFree() {
        assertThat(engine.generateText("  ")).isEmpty();
    }
}
