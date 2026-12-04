package de.augmentia.qoc.workflowrunner.runner;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Read model reconstructed from the engine journal. It is deliberately not
 * persisted separately: the {@code WorkflowRun*} events are the source of
 * truth and this snapshot can be rebuilt at any time.
 */
public record WorkflowRunSnapshot(
        String runId,
        String sessionId,
        String parentRunId,
        String workflowId,
        String workflowName,
        String definitionVersion,
        String contentHash,
        String input,
        String status,
        String currentNodeId,
        String activeNodeId,
        String pausedNodeId,
        Map<String, Object> nodeOutputs,
        Map<String, String> nodeSessions,
        Map<String, Object> workflowState,
        List<String> completedNodes,
        int resumeCount,
        String error,
        boolean active,
        boolean resumable,
        Instant startedAt,
        Instant updatedAt,
        String agentConfigHash,
        String parentNodeId
) {
    public WorkflowRunSnapshot {
        if (runId == null) runId = "";
        if (sessionId == null) sessionId = "";
        if (parentRunId == null) parentRunId = "";
        if (workflowId == null) workflowId = "";
        if (workflowName == null || workflowName.isBlank()) workflowName = workflowId;
        if (definitionVersion == null) definitionVersion = "";
        if (contentHash == null) contentHash = "";
        if (input == null) input = "";
        if (status == null) status = "RUNNING";
        if (pausedNodeId == null) pausedNodeId = "";
        if (nodeOutputs == null) nodeOutputs = Map.of();
        if (nodeSessions == null) nodeSessions = Map.of();
        if (workflowState == null) workflowState = Map.of();
        if (completedNodes == null) completedNodes = List.of();
        if (error == null) error = "";
        if (startedAt == null) startedAt = Instant.EPOCH;
        if (updatedAt == null) updatedAt = startedAt;
        if (agentConfigHash == null) agentConfigHash = "";
        if (parentNodeId == null) parentNodeId = "";
    }

    /** Backward-compatible constructor without the pinned agent hash. */
    public WorkflowRunSnapshot(
            String runId, String sessionId, String parentRunId, String workflowId,
            String workflowName, String definitionVersion, String contentHash, String input,
            String status, String currentNodeId, String activeNodeId, String pausedNodeId,
            Map<String, Object> nodeOutputs, Map<String, String> nodeSessions,
            Map<String, Object> workflowState, List<String> completedNodes, int resumeCount,
            String error, boolean active, boolean resumable, Instant startedAt, Instant updatedAt) {
        this(runId, sessionId, parentRunId, workflowId, workflowName, definitionVersion,
                contentHash, input, status, currentNodeId, activeNodeId, pausedNodeId,
                nodeOutputs, nodeSessions, workflowState, completedNodes, resumeCount, error,
                active, resumable, startedAt, updatedAt, "", "");
    }

    /** Backward-compatible constructor with an agent hash but no parent node. */
    public WorkflowRunSnapshot(
            String runId, String sessionId, String parentRunId, String workflowId,
            String workflowName, String definitionVersion, String contentHash, String input,
            String status, String currentNodeId, String activeNodeId, String pausedNodeId,
            Map<String, Object> nodeOutputs, Map<String, String> nodeSessions,
            Map<String, Object> workflowState, List<String> completedNodes, int resumeCount,
            String error, boolean active, boolean resumable, Instant startedAt, Instant updatedAt,
            String agentConfigHash) {
        this(runId, sessionId, parentRunId, workflowId, workflowName, definitionVersion,
                contentHash, input, status, currentNodeId, activeNodeId, pausedNodeId,
                nodeOutputs, nodeSessions, workflowState, completedNodes, resumeCount, error,
                active, resumable, startedAt, updatedAt, agentConfigHash, "");
    }
}
