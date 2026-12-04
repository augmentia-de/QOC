package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.core.model.StoredEvent;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.runtime.QocEngine;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads workflow run state from the engine journal.
 *
 * <p>No run table exists. {@link #load(SessionId)} replays the
 * {@code WorkflowRun*} events of one session; {@link #scan(int)} finds
 * workflow sessions by their title prefix and limits the scan.</p>
 */
public final class WorkflowRunJournal {

    private final QocEngine engine;
    private final Stores stores;

    public WorkflowRunJournal(QocEngine engine) {
        if (engine == null) throw new IllegalArgumentException("engine must not be null");
        this.engine = engine;
        this.stores = engine.stores();
    }

    public Optional<WorkflowRunSnapshot> load(String runId) {
        try {
            return load(SessionId.parse(runId));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public Optional<WorkflowRunSnapshot> load(SessionId session) {
        List<StoredEvent> history;
        try {
            history = stores.journal().history(session.value(), Seq.zero());
        } catch (RuntimeException e) {
            return Optional.empty();
        }
        if (history.isEmpty()) return Optional.empty();

        String runId = null;
        String parentRunId = "";
        String workflowId = null;
        String workflowName = null;
        String definitionVersion = "";
        String contentHash = "";
        String agentConfigHash = "";
        String parentNodeId = "";
        String input = "";
        String status = null;
        String currentNodeId = null;
        String activeNodeId = null;
        String pausedNodeId = null;
        String error = "";
        int resumeCount = 0;
        Instant startedAt = null;
        Instant updatedAt = null;
        List<String> completedNodes = new ArrayList<>();
        Map<String, Object> nodeOutputs = new LinkedHashMap<>();
        Map<String, String> nodeSessions = new LinkedHashMap<>();
        Map<String, Object> workflowState = new LinkedHashMap<>();
        boolean terminated = false;

        for (StoredEvent event : history) {
            if (event.time() != null) {
                if (startedAt == null) startedAt = event.time();
                updatedAt = event.time();
            }
            if (event.payload() instanceof SessionEvent.WorkflowRunStarted started) {
                runId = started.runId();
                parentRunId = started.parentRunId() == null ? "" : started.parentRunId();
                workflowId = started.workflowId();
                if (started.workflowName() != null && !started.workflowName().isBlank()) {
                    workflowName = started.workflowName();
                }
                definitionVersion = started.definitionVersion();
                contentHash = started.contentHash();
                agentConfigHash = started.agentConfigHash() == null ? "" : started.agentConfigHash();
                parentNodeId = started.parentNodeId() == null ? "" : started.parentNodeId();
                input = started.input();
                workflowState.put("lastResult", started.input());
                if (started.time() != null) startedAt = started.time();
            } else if (event.payload() instanceof SessionEvent.WorkflowNodeStarted nodeStarted) {
                activeNodeId = nodeStarted.nodeId();
            } else if (event.payload() instanceof SessionEvent.WorkflowNodeCompleted completed) {
                Object output = completed.output() != null ? completed.output() : completed.outputText();
                nodeOutputs.put(completed.nodeId(), WorkflowValues.canonical(output));
                if (completed.childSessionId() != null && !completed.childSessionId().isBlank()) {
                    nodeSessions.put(completed.nodeId(), completed.childSessionId());
                }
                if ("PAUSED".equalsIgnoreCase(completed.status())) {
                    // A HITL pause is not a completed graph step. Keep the
                    // previous node as the resume anchor so getNextNodeId()
                    // selects the HITL node again and its decision is applied.
                    pausedNodeId = completed.nodeId();
                } else {
                    pausedNodeId = null;
                    completedNodes.add(completed.nodeId());
                    workflowState.put("lastResult", completed.outputText());
                    currentNodeId = completed.nodeId();
                }
                if (completed.stateDelta() != null) {
                    for (Map.Entry<String, Object> entry : completed.stateDelta().entrySet()) {
                        workflowState.put(entry.getKey(), WorkflowValues.canonical(entry.getValue()));
                    }
                }
                activeNodeId = null;
            } else if (event.payload() instanceof SessionEvent.WorkflowNodeFailed failed) {
                activeNodeId = failed.nodeId();
                error = failureText(failed.error());
            } else if (event.payload() instanceof SessionEvent.WorkflowRunResumed) {
                resumeCount++;
                // The run is executing again. If the process dies before the
                // next terminal/pause event, recovery sees RUNNING and can
                // resume it; a HITL pause writes PAUSED again below.
                if (!terminated) status = "RUNNING";
                // The run is no longer parked at the HITL node. If the
                // resumed dispatch pauses again, the next PAUSED completion
                // sets the field again.
                pausedNodeId = null;
                error = "";
            } else if (event.payload() instanceof SessionEvent.WorkflowRunFinished finished) {
                // A user termination is terminal and must not be overwritten by
                // a late COMPLETED/FAILED write from the workflow thread.
                if ("TERMINATED".equalsIgnoreCase(finished.status())) {
                    status = "TERMINATED";
                    terminated = true;
                } else if (!terminated) {
                    status = finished.status();
                    if ("COMPLETED".equalsIgnoreCase(status)) error = "";
                }
                if (!"PAUSED".equalsIgnoreCase(status)) {
                    pausedNodeId = null;
                }
            } else if (event.payload() instanceof SessionEvent.WorkflowRunFailed failed) {
                if (!terminated) {
                    status = "FAILED";
                    pausedNodeId = null;
                    error = failureText(failed.error());
                }
            }
        }

        if (workflowName == null || workflowName.isBlank()) {
            String base = (workflowId == null || workflowId.isBlank()) ? runId : workflowId;
            workflowName = base + " " + (startedAt == null ? Instant.EPOCH : startedAt);
        }
        if (runId == null) return Optional.empty();
        if (status == null) status = "RUNNING";
        boolean active = engine.isActive(session);
        boolean resumable = !active && !"COMPLETED".equalsIgnoreCase(status)
                && !"CANCELLED".equalsIgnoreCase(status)
                && !"TERMINATED".equalsIgnoreCase(status);

        return Optional.of(new WorkflowRunSnapshot(
                runId, session.value(), parentRunId, workflowId, workflowName, definitionVersion, contentHash, input,
                status, currentNodeId, activeNodeId, pausedNodeId,
                Collections.unmodifiableMap(new LinkedHashMap<>(nodeOutputs)),
                Collections.unmodifiableMap(new LinkedHashMap<>(nodeSessions)),
                Collections.unmodifiableMap(new LinkedHashMap<>(workflowState)),
                List.copyOf(completedNodes),
                resumeCount, error, active, resumable,
                startedAt == null ? Instant.EPOCH : startedAt,
                updatedAt == null ? Instant.EPOCH : updatedAt,
                agentConfigHash,
                parentNodeId));
    }

    /** Lists workflow runs, newest first. */
    public List<WorkflowRunSnapshot> scan(int limit) {
        int max = Math.max(1, limit);
        List<SessionInfo> sessions;
        try {
            sessions = stores.sessions().listByTitlePrefix("workflow:");
        } catch (RuntimeException e) {
            return List.of();
        }
        return sessions.stream()
                .sorted(Comparator.comparing(SessionInfo::updated).reversed())
                .limit(max)
                .map(SessionInfo::id)
                .map(this::load)
                .flatMap(Optional::stream)
                .toList();
    }

    private static String failureText(de.augmentia.oc.engine.core.model.SessionError error) {
        return error == null ? "" : error.toString();
    }
}
