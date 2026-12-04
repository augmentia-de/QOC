package de.augmentia.oc.engine.core.noop;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.store.HumanTaskStore;

import java.time.Instant;
import java.util.List;

/** No-op default for deployments without durable HITL tasks. */
public final class NoOpHumanTasks implements HumanTaskStore {

    public static final NoOpHumanTasks INSTANCE = new NoOpHumanTasks();

    private NoOpHumanTasks() {
    }

    @Override public void upsert(HumanTask task) {}
    @Override public Option<HumanTask> find(String id) { return Option.none(); }
    @Override public Option<HumanTask> findOpen(String runId, String nodeId) { return Option.none(); }
    @Override public List<HumanTask> listOpen() { return List.of(); }
    @Override public boolean decide(String id, String decision, String feedback, Instant at) { return false; }
    @Override public boolean expire(String id, Instant at) { return false; }
    @Override public void cancelForRun(String runId) {}
    @Override public int deleteResolvedBefore(Instant cutoff) { return 0; }
}
