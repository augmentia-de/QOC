package de.augmentia.oc.engine.contract;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.port.store.HumanTaskStore;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Contract of {@link HumanTaskStore}, run against memory and PostgreSQL. */
class HumanTaskStoreContract {

    @ParameterizedTest
    @MethodSource("de.augmentia.oc.engine.contract.Contracts#humanTasks")
    void openTaskCanBeFoundDecidedAndCancelled(HumanTaskStore store) {
        String id = "task-" + UUID.randomUUID();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        HumanTask task = task(id, "run-" + id, now, HumanTask.Status.OPEN);

        store.upsert(task);
        assertThat(store.find(id).orElseThrow().status()).isEqualTo(HumanTask.Status.OPEN);
        assertThat(store.findOpen(task.runId(), task.nodeId()).isPresent()).isTrue();
        assertThat(store.listOpen()).extracting(HumanTask::id).contains(id);

        assertThat(store.decide(id, "approved", "ok", now.plusSeconds(1))).isTrue();
        HumanTask decided = store.find(id).orElseThrow();
        assertThat(decided.status()).isEqualTo(HumanTask.Status.DECIDED);
        assertThat(decided.decision()).isEqualTo("approved");
        assertThat(store.decide(id, "again", "", now)).isFalse();

        String cancelId = "task-" + UUID.randomUUID();
        store.upsert(task(cancelId, "run-cancel-" + cancelId, now, HumanTask.Status.OPEN));
        store.cancelForRun("run-cancel-" + cancelId);
        assertThat(store.find(cancelId).orElseThrow().status()).isEqualTo(HumanTask.Status.CANCELLED);

        store.deleteResolvedBefore(now.plusSeconds(60));
        assertThat(store.find(id).isEmpty()).isTrue();
        assertThat(store.find(cancelId).isEmpty()).isTrue();
    }

    private static HumanTask task(String id, String runId, Instant now, HumanTask.Status status) {
        return new HumanTask(id, runId, runId, "wf", "node", "title", "human", status,
                now, Instant.EPOCH, "", "", "api", Instant.EPOCH);
    }
}
