package de.augmentia.qoc.workflowrunner.policy;

import de.augmentia.qoc.workflowrunner.config.FactoryData;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ExecutionPolicyLoaderTest {

    @Test
    void loadsClasspathPolicy() {
        ExecutionPolicy p = ExecutionPolicyLoader.load(FactoryData.of(Path.of("/nonexistent-factory-data")));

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

    @Test
    void missingFileReturnsDefaults() {
        ExecutionPolicy p = ExecutionPolicyLoader.load(FactoryData.of(Path.of("/nonexistent")));
        // no classpath fallback is skipped: the classpath resource exists, so the
        // loaded values equal the documented defaults either way
        assertEquals(ExecutionPolicy.defaults().globalLimits(), p.globalLimits());
    }

    @Test
    void externalDirectoryPolicyOverridesClasspath(@TempDir Path dir) throws Exception {
        Path policies = Files.createDirectories(dir.resolve("policies"));
        Files.writeString(policies.resolve("execution_policy.yaml"), """
                global_limits:
                  max_total_workflow_iterations: 3
                  max_wall_clock_seconds: 60
                  max_total_tokens_per_run: 1000
                  max_total_cost_usd_per_run: 1.5
                  max_tool_calls_per_run: 5
                  max_subagent_invocations_per_run: 2
                """, StandardCharsets.UTF_8);

        ExecutionPolicy p = ExecutionPolicyLoader.load(FactoryData.of(dir));

        assertEquals(3, p.globalLimits().maxTotalWorkflowIterations());
        assertEquals(60, p.globalLimits().maxWallClockSeconds());
        assertEquals(1000, p.globalLimits().maxTotalTokensPerRun());
        assertEquals(1.5, p.globalLimits().maxTotalCostUsdPerRun());
        assertEquals(5, p.globalLimits().maxToolCallsPerRun());
        assertEquals(2, p.globalLimits().maxSubagentInvocationsPerRun());
    }

    @Test
    void loadsFromExternalDirectory(@TempDir Path dir) throws Exception {
        Path policies = Files.createDirectories(dir.resolve("policies"));
        Files.writeString(policies.resolve("execution_policy.yaml"), "global_limits: {}", StandardCharsets.UTF_8);

        ExecutionPolicy p = ExecutionPolicyLoader.load(FactoryData.of(dir));
        assertNotNull(p);
    }

    @Test
    void loadsFromClasspathWithoutExternalFile(@TempDir Path dir) {
        ExecutionPolicy p = ExecutionPolicyLoader.load(FactoryData.of(dir));
        assertNotNull(p);
        assertEquals(8, p.globalLimits().maxTotalWorkflowIterations());
    }

    @Test
    void corruptPolicySurfacesAsError(@TempDir Path dir) throws Exception {
        Path policies = Files.createDirectories(dir.resolve("policies"));
        Files.writeString(policies.resolve("execution_policy.yaml"),
                "global_limits: [not, a, mapping]\n\tinvalid: yaml", StandardCharsets.UTF_8);

        assertThrows(IllegalStateException.class,
                () -> ExecutionPolicyLoader.load(FactoryData.of(dir)));
    }
}
