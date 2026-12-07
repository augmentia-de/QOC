package de.augmentia.qoc.workflowrunner.runner;

/**
 * Cross-instance termination lookup. {@link WorkflowRunControl} only knows
 * runs started by this process; a terminate request handled by another
 * instance is visible in the durable run journal.
 */
@FunctionalInterface
public interface RunTerminationProbe {

    RunTerminationProbe NONE = runId -> false;

    boolean isTerminated(String runId);
}
