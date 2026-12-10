package de.augmentia.oc.engine.http;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectionDriftMonitorTest {

    @Test
    void repairsOnlyInactiveSessionsWhenEnabled() {
        List<String> repaired = new ArrayList<>();
        ProjectionDriftMonitor monitor = new ProjectionDriftMonitor(
                10, true,
                limit -> List.of(drift("active"), drift("idle")),
                repaired::add,
                "active"::equals);

        monitor.runOnce();

        assertThat(repaired).containsExactly("idle");
    }

    @Test
    void reportsWithoutRepairingWhenDisabled() {
        List<String> repaired = new ArrayList<>();
        ProjectionDriftMonitor monitor = new ProjectionDriftMonitor(
                10, false,
                limit -> List.of(drift("idle")),
                repaired::add,
                sessionId -> false);

        monitor.runOnce();

        assertThat(repaired).isEmpty();
    }

    @Test
    void startupCheckRunsOnceAndStops() throws Exception {
        CountDownLatch repaired = new CountDownLatch(1);
        ProjectionDriftMonitor monitor = new ProjectionDriftMonitor(
                10, true,
                limit -> List.of(drift("idle")),
                sessionId -> repaired.countDown(),
                sessionId -> false);

        monitor.runOnceAfter(0);

        assertThat(repaired.await(2, TimeUnit.SECONDS)).isTrue();
    }

    private static Engine.ProjectionDrift drift(String sessionId) {
        return new Engine.ProjectionDrift(sessionId,
                new ConversationProjectionService.Verification(true, 1, 0, List.of("missing")));
    }
}
