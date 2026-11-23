package de.augmentia.qoc.workflowrunner.policy;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Central execution policy for the Java Software Factory.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExecutionPolicy(
        GlobalLimits globalLimits,
        Map<String, ComponentLimits> perComponentLimits,
        RetryAndBackoff retryAndBackoff
) {
    public ExecutionPolicy {
        if (globalLimits == null) globalLimits = GlobalLimits.defaults();
        if (perComponentLimits == null) perComponentLimits = Map.of();
        if (retryAndBackoff == null) retryAndBackoff = RetryAndBackoff.defaults();
    }

    public record GlobalLimits(
            int maxTotalWorkflowIterations,
            long maxWallClockSeconds,
            long maxTotalTokensPerRun,
            double maxTotalCostUsdPerRun,
            int maxToolCallsPerRun,
            int maxSubagentInvocationsPerRun
    ) {
        public static GlobalLimits defaults() {
            return new GlobalLimits(8, 2400, 450000, 15.0, 120, 18);
        }
    }

    public record ComponentLimits(
            int maxFixIterations,
            int maxRecipeSynthesisAttempts,
            int maxEvaluatorOptimizerCycles,
            int maxGateRecoveryCycles,
            int maxIncrements,
            int maxRetriesPerIncrement,
            int maxTestRefinementCycles
    ) {
        public static ComponentLimits defaults() {
            return new ComponentLimits(3, 2, 2, 2, 12, 2, 1);
        }
    }

    public record RetryAndBackoff(
            int defaultBackoffSeconds,
            double backoffMultiplier,
            int maxBackoffSeconds,
            int abortOnIdenticalErrorFingerprintCount,
            boolean detectAgentPingPong,
            int pingPongWindowSteps,
            boolean escalateToHitlOnExhaustion
    ) {
        public static RetryAndBackoff defaults() {
            return new RetryAndBackoff(5, 2.0, 60, 2, true, 4, true);
        }
    }

    public static ExecutionPolicy defaults() {
        return new ExecutionPolicy(GlobalLimits.defaults(), Map.of(), RetryAndBackoff.defaults());
    }

    public static ExecutionPolicy load(Path path) throws IOException {
        if (path == null || !Files.exists(path)) return defaults();
        try (InputStream in = Files.newInputStream(path)) {
            return load(in);
        }
    }

    public static ExecutionPolicy load(InputStream in) throws IOException {
        YAMLMapper mapper = new YAMLMapper();
        // YAML uses snake_case keys; map to record fields via @JsonProperty would be ideal,
        // but we use a tolerant manual mapping for the known structure.
        var node = mapper.readTree(in);
        if (node == null || !node.isObject()) return defaults();

        var gl = node.get("global_limits");
        GlobalLimits globalLimits = GlobalLimits.defaults();
        if (gl != null && gl.isObject()) {
            globalLimits = new GlobalLimits(
                    intOr(gl, "max_total_workflow_iterations", 8),
                    longOr(gl, "max_wall_clock_seconds", 2400),
                    longOr(gl, "max_total_tokens_per_run", 450000),
                    doubleOr(gl, "max_total_cost_usd_per_run", 15.0),
                    intOr(gl, "max_tool_calls_per_run", 120),
                    intOr(gl, "max_subagent_invocations_per_run", 18));
        }

        var r = node.get("retry_and_backoff");
        RetryAndBackoff retry = RetryAndBackoff.defaults();
        if (r != null && r.isObject()) {
            retry = new RetryAndBackoff(
                    intOr(r, "default_backoff_seconds", 5),
                    doubleOr(r, "backoff_multiplier", 2.0),
                    intOr(r, "max_backoff_seconds", 60),
                    intOr(r, "abort_on_identical_error_fingerprint_count", 2),
                    boolOr(r, "detect_agent_ping_pong", true),
                    intOr(r, "ping_pong_window_steps", 4),
                    boolOr(r, "escalate_to_hitl_on_exhaustion", true));
        }

        var pcl = node.get("per_component_limits");
        Map<String, ComponentLimits> perComponent = new LinkedHashMap<>();
        if (pcl != null && pcl.isObject()) {
            pcl.fields().forEachRemaining(e -> {
                var c = e.getValue();
                if (c != null && c.isObject()) {
                    perComponent.put(e.getKey(), new ComponentLimits(
                            intOr(c, "max_fix_iterations", 3),
                            intOr(c, "max_recipe_synthesis_attempts", 2),
                            intOr(c, "max_evaluator_optimizer_cycles", 2),
                            intOr(c, "max_gate_recovery_cycles", 2),
                            intOr(c, "max_increments", 12),
                            intOr(c, "max_retries_per_increment", 2),
                            intOr(c, "max_test_refinement_cycles", 1)));
                }
            });
        }

        return new ExecutionPolicy(globalLimits, perComponent, retry);
    }

    private static int intOr(com.fasterxml.jackson.databind.JsonNode n, String key, int def) {
        var v = n.get(key);
        return (v != null && v.isNumber()) ? v.asInt() : def;
    }
    private static long longOr(com.fasterxml.jackson.databind.JsonNode n, String key, long def) {
        var v = n.get(key);
        return (v != null && v.isNumber()) ? v.asLong() : def;
    }
    private static double doubleOr(com.fasterxml.jackson.databind.JsonNode n, String key, double def) {
        var v = n.get(key);
        return (v != null && v.isNumber()) ? v.asDouble() : def;
    }
    private static boolean boolOr(com.fasterxml.jackson.databind.JsonNode n, String key, boolean def) {
        var v = n.get(key);
        return (v != null && v.isBoolean()) ? v.asBoolean() : def;
    }
}