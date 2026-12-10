package de.augmentia.qoc.host;

import de.augmentia.oc.engine.http.Engine;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Ported from the Quarkus host: helper-LLM limits are enforced before the provider call. */
class EngineHelperLlmLimitsTest extends SpringHttpTestSupport {

    @Autowired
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
