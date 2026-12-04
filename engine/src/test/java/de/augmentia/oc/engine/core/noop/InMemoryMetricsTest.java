package de.augmentia.oc.engine.core.noop;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryMetricsTest {

    @Test
    void countsAndSortsByKey() {
        InMemoryMetrics metrics = new InMemoryMetrics();
        metrics.count("qoc_tool_calls", 2, Map.of("tool", "read"));
        metrics.count("qoc_tool_calls", 3, Map.of("tool", "read"));
        metrics.observe("qoc_step_latency_ms", 42, Map.of());

        assertThat(metrics.snapshot())
                .containsEntry("qoc_tool_calls{tool=read}", 5L)
                .containsEntry("qoc_step_latency_ms", 42L);
    }
}
