package de.augmentia.qoc.workflowrunner.policy;

import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

class ExecutionPolicyLoaderTest {

    @Test
    void loadsClasspathPolicy() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/policy/execution_policy.yaml")) {
            assertNotNull(in);
            ExecutionPolicy p = ExecutionPolicy.load(in);
            assertEquals(8, p.globalLimits().maxTotalWorkflowIterations());
            assertEquals(2400, p.globalLimits().maxWallClockSeconds());
            assertEquals(450000, p.globalLimits().maxTotalTokensPerRun());
            assertEquals(15.0, p.globalLimits().maxTotalCostUsdPerRun());
            assertEquals(120, p.globalLimits().maxToolCallsPerRun());
            assertEquals(18, p.globalLimits().maxSubagentInvocationsPerRun());
            assertEquals(2, p.retryAndBackoff().abortOnIdenticalErrorFingerprintCount());
            assertTrue(p.retryAndBackoff().detectAgentPingPong());
            assertFalse(p.perComponentLimits().isEmpty());
            assertTrue(p.perComponentLimits().containsKey("wf_migration"));
        }
    }

    @Test
    void missingFileReturnsDefaults() throws Exception {
        ExecutionPolicy p = ExecutionPolicy.load((java.nio.file.Path) null);
        assertNotNull(p);
        assertEquals(8, p.globalLimits().maxTotalWorkflowIterations());
    }

    @Test
    void defaultsNotNull() {
        ExecutionPolicy p = ExecutionPolicy.defaults();
        assertNotNull(p.globalLimits());
        assertNotNull(p.retryAndBackoff());
    }
}