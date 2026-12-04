package de.augmentia.qoc.workflowrunner.generate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GenerateConfigTest {

    @AfterEach
    void clearProperties() {
        System.clearProperty("ENGINE_WORKFLOW_GENERATE_ENABLED");
        System.clearProperty("ENGINE_WORKFLOW_GENERATE_VIA_WORKFLOW");
        System.clearProperty("ENGINE_WORKFLOW_GENERATE_MAX_RETRIES");
    }

    @Test
    void readsOptInFlagsAndRetryLimit() {
        System.setProperty("ENGINE_WORKFLOW_GENERATE_ENABLED", "true");
        System.setProperty("ENGINE_WORKFLOW_GENERATE_VIA_WORKFLOW", "1");
        System.setProperty("ENGINE_WORKFLOW_GENERATE_MAX_RETRIES", "5");

        assertTrue(GenerateConfig.enabled());
        assertTrue(GenerateConfig.viaWorkflow());
        assertEquals(5, GenerateConfig.maxRetries());
    }

    @Test
    void usesSafeDefaults() {
        assertFalse(GenerateConfig.enabled());
        assertFalse(GenerateConfig.viaWorkflow());
        assertEquals(3, GenerateConfig.maxRetries());
    }
}
