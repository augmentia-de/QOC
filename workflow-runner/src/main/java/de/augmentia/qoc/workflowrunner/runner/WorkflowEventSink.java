package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.SessionError;

import java.util.Map;

/**
 * Durable workflow event sink. Implementations append {@code WorkflowRun*}
 * events to the engine journal; the DB therefore only stores the workflow
 * specification and never a parallel run-state table.
 */
public interface WorkflowEventSink {

    void runStarted(String workflowId, String definitionVersion, String contentHash, String input, String workflowName);

    /**
     * Records the parent run for a sub-workflow. Sinks that do not persist a
     * parent link keep the historical behaviour.
     */
    default void runStarted(String workflowId, String definitionVersion, String contentHash,
                            String input, String workflowName, String parentRunId) {
        runStarted(workflowId, definitionVersion, contentHash, input, workflowName, parentRunId, "", "");
    }

    /** Records the pinned agent configuration hash for reproducible resumes. */
    default void runStarted(String workflowId, String definitionVersion, String contentHash,
                            String input, String workflowName, String parentRunId,
                            String agentConfigHash) {
        runStarted(workflowId, definitionVersion, contentHash, input, workflowName, parentRunId,
                agentConfigHash, "");
    }

    /** Records the parent node of a sub-workflow for idempotent reuse. */
    default void runStarted(String workflowId, String definitionVersion, String contentHash,
                            String input, String workflowName, String parentRunId,
                            String agentConfigHash, String parentNodeId) {
        runStarted(workflowId, definitionVersion, contentHash, input, workflowName);
    }

    default void runStarted(String workflowId, String definitionVersion, String contentHash, String input) {
        runStarted(workflowId, definitionVersion, contentHash, input, "");
    }

    void nodeStarted(String nodeId, int attempt);

    void nodeCompleted(String nodeId, String status, String outputText, Object output,
                       String childSessionId, Map<String, Object> stateDelta);

    void nodeFailed(String nodeId, SessionError error, int attempt);

    void runResumed(int attempt);

    void runFinished(String status);

    void runFailed(SessionError error);

    /** No-op sink for tests and callers that do not persist workflow state. */
    static WorkflowEventSink none() {
        return new WorkflowEventSink() {
            @Override public void runStarted(String workflowId, String definitionVersion,
                                             String contentHash, String input, String workflowName) {}
            @Override public void nodeStarted(String nodeId, int attempt) {}
            @Override public void nodeCompleted(String nodeId, String status, String outputText,
                                                Object output, String childSessionId,
                                                Map<String, Object> stateDelta) {}
            @Override public void nodeFailed(String nodeId, SessionError error, int attempt) {}
            @Override public void runResumed(int attempt) {}
            @Override public void runFinished(String status) {}
            @Override public void runFailed(SessionError error) {}
        };
    }
}
