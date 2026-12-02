package de.augmentia.qoc.workflowrunner.factory.scaffold;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Guards the BOM-to-template variable mapping. */
class ScaffolderVariablesTest {

    @Test
    void bomKeyGetsVersionSuffixAlias() {
        Map<String, String> vars = Scaffolder.variables(
                "spring-boot-service", "payment-service", "com.example.payment",
                Map.of("spring-boot", "3.3.5", "archunit", "1.3.0"));

        assertEquals("3.3.5", vars.get("spring_boot_version"));
        assertEquals("3.3.5", vars.get("spring_boot"));
        assertEquals("1.3.0", vars.get("archunit_version"));
    }

    @Test
    void defaultSpringBootVersionIsAlwaysPresent() {
        Map<String, String> vars = Scaffolder.variables(
                "spring-boot-service", "payment-service", "com.example.payment", Map.of());
        assertEquals("3.3.5", vars.get("spring_boot_version"));
    }

    @Test
    void renderLeavesUnknownPlaceholdersVisible() {
        assertEquals("{{{unknown}}}", Scaffolder.render("{{{unknown}}}", Map.of()));
    }
}
