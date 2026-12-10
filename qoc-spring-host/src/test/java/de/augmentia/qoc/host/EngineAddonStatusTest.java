package de.augmentia.qoc.host;

import de.augmentia.oc.engine.http.Engine;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Ported from the Quarkus host: addon status reports the registration path. */
class EngineAddonStatusTest extends SpringHttpTestSupport {

    @Autowired
    Engine engine;

    @Test
    void reportsStorageAndToolRegistrationPath() {
        Map<String, Object> status = engine.addonStatus();

        assertThat(status).containsKeys("storage", "dbKind", "instanceMode",
                "memory", "decision", "provenance", "toolContributors",
                "serviceLoaderAddons");
        assertThat(status.get("instanceMode")).isEqualTo("single");
        assertThat((java.util.List<?>) status.get("toolContributors")).isNotEmpty();
        @SuppressWarnings("unchecked")
        java.util.Map<String, java.util.List<String>> addons =
                (java.util.Map<String, java.util.List<String>>) status.get("serviceLoaderAddons");
        assertThat(addons).containsKeys("undo", "decision", "provenance", "guardrails");
    }
}
