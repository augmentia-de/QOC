package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.HumanTask;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryHumanTasksTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void upsertsFindsDecidesAndCancels() {
        InMemoryHumanTasks store = new InMemoryHumanTasks();
        HumanTask task = task("task-1", "run-1", "node-1", HumanTask.Status.OPEN);

        store.upsert(task);
        assertThat(store.find("task-1").orElseThrow()).isEqualTo(task);
        assertThat(store.findOpen("run-1", "node-1").isPresent()).isTrue();
        assertThat(store.listOpen()).containsExactly(task);

        assertThat(store.decide("task-1", "approved", "ok", NOW.plusSeconds(1))).isTrue();
        HumanTask decided = store.find("task-1").orElseThrow();
        assertThat(decided.status()).isEqualTo(HumanTask.Status.DECIDED);
        assertThat(decided.decision()).isEqualTo("approved");
        assertThat(decided.feedback()).isEqualTo("ok");
        assertThat(store.decide("task-1", "again", "", NOW)).isFalse();

        store.upsert(task("task-2", "run-1", "node-2", HumanTask.Status.OPEN));
        store.cancelForRun("run-1");
        assertThat(store.find("task-2").orElseThrow().status()).isEqualTo(HumanTask.Status.CANCELLED);
    }

    @Test
    void expiresAndPurgesResolvedTasks() {
        InMemoryHumanTasks store = new InMemoryHumanTasks();
        store.upsert(task("task-1", "run-1", "node-1", HumanTask.Status.OPEN));

        assertThat(store.expire("task-1", NOW)).isTrue();
        assertThat(store.find("task-1").orElseThrow().status()).isEqualTo(HumanTask.Status.EXPIRED);
        assertThat(store.deleteResolvedBefore(NOW.plusSeconds(1))).isEqualTo(1);
        assertThat(store.find("task-1").isEmpty()).isTrue();
    }

    private static HumanTask task(String id, String runId, String nodeId, HumanTask.Status status) {
        return new HumanTask(id, runId, runId, "wf", nodeId, "title", "human", status,
                NOW, Instant.EPOCH, "", "", "api", Instant.EPOCH);
    }
}
