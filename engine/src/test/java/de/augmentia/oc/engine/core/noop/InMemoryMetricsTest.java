package de.augmentia.oc.engine.core.noop;

import de.augmentia.oc.engine.core.port.runtime.MetricsPort;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryMetricsTest {

    @Test
    void metricsPortDefaultsDelegate() {
        MetricsPort metrics = new MetricsPort() {
            private long count;
            private long observed;

            @Override
            public void count(String name, long delta, Map<String, String> tags) {
                count += delta;
            }

            @Override
            public void observe(String name, long value, Map<String, String> tags) {
                observed = value;
            }

            @Override
            public Map<String, Long> snapshot() {
                assertThat(count).isEqualTo(2);
                assertThat(observed).isEqualTo(7);
                return Map.of();
            }
        };

        metrics.count("x");
        metrics.count("x", Map.of("a", "b"));
        metrics.observe("y", 7);
        assertThat(metrics.snapshot()).isEmpty();
    }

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
