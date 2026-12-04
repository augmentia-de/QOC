package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.store.HumanTaskStore;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Process-local HITL task store for memory mode and tests. */
public final class InMemoryHumanTasks implements HumanTaskStore {

    private final ConcurrentHashMap<String, HumanTask> tasks = new ConcurrentHashMap<>();

    @Override
    public void upsert(HumanTask task) {
        if (task == null) return;
        tasks.put(task.id(), task);
    }

    @Override
    public Option<HumanTask> find(String id) {
        return Option.of(tasks.get(id));
    }

    @Override
    public Option<HumanTask> findOpen(String runId, String nodeId) {
        return tasks.values().stream()
                .filter(task -> task.status() == HumanTask.Status.OPEN)
                .filter(task -> task.runId().equals(runId == null ? "" : runId))
                .filter(task -> task.nodeId().equals(nodeId == null ? "" : nodeId))
                .max(Comparator.comparing(HumanTask::createdAt))
                .map(Option::of)
                .orElse(Option.none());
    }

    @Override
    public List<HumanTask> listOpen() {
        return tasks.values().stream()
                .filter(task -> task.status() == HumanTask.Status.OPEN)
                .sorted(Comparator.comparing(HumanTask::createdAt))
                .toList();
    }

    @Override
    public boolean decide(String id, String decision, String feedback, Instant at) {
        HumanTask current = tasks.get(id);
        if (current == null || current.status() != HumanTask.Status.OPEN) return false;
        tasks.put(id, new HumanTask(current.id(), current.runId(), current.sessionId(),
                current.workflowId(), current.nodeId(), current.title(), current.assignee(),
                HumanTask.Status.DECIDED, current.createdAt(), current.deadline(),
                decision == null ? "" : decision, feedback == null ? "" : feedback,
                current.channel(), at == null ? Instant.EPOCH : at));
        return true;
    }

    @Override
    public boolean expire(String id, Instant at) {
        HumanTask current = tasks.get(id);
        if (current == null || current.status() != HumanTask.Status.OPEN) return false;
        tasks.put(id, new HumanTask(current.id(), current.runId(), current.sessionId(),
                current.workflowId(), current.nodeId(), current.title(), current.assignee(),
                HumanTask.Status.EXPIRED, current.createdAt(), current.deadline(),
                "expired", "", current.channel(), at == null ? Instant.EPOCH : at));
        return true;
    }

    @Override
    public void cancelForRun(String runId) {
        String key = runId == null ? "" : runId;
        tasks.replaceAll((id, task) -> task.status() == HumanTask.Status.OPEN
                && task.runId().equals(key)
                ? new HumanTask(task.id(), task.runId(), task.sessionId(), task.workflowId(),
                task.nodeId(), task.title(), task.assignee(), HumanTask.Status.CANCELLED,
                task.createdAt(), task.deadline(), "cancelled", task.feedback(),
                task.channel(), Instant.EPOCH)
                : task);
    }

    @Override
    public int deleteResolvedBefore(Instant cutoff) {
        if (cutoff == null) return 0;
        int before = tasks.size();
        tasks.entrySet().removeIf(entry -> entry.getValue().status() != HumanTask.Status.OPEN
                && entry.getValue().decidedAt().isBefore(cutoff));
        return before - tasks.size();
    }
}
