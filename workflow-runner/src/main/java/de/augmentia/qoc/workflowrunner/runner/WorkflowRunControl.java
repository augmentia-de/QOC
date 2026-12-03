package de.augmentia.qoc.workflowrunner.runner;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Process-local registry of workflow runs and their parent/child relationships.
 *
 * <p>The registry is the cooperative cancellation surface for a run tree. A
 * terminate request flips the {@code terminated} flag of the root and every
 * known descendant; {@link WorkflowStepProviderImpl} checks the flag before it
 * dispatches the next node. Thread interrupts remain a best-effort fast path
 * for blocking I/O, but the flag is the source of truth because an interrupt
 * can be swallowed by a provider or tool.</p>
 *
 * <p>The registry is intentionally in-memory: durable termination is recorded
 * as a {@code WorkflowRunFinished("TERMINATED")} journal event, so a restart
 * does not need to reconstruct the live tree.</p>
 */
public final class WorkflowRunControl {

    private static final WorkflowRunControl SHARED = new WorkflowRunControl();

    private record RunState(String runId, String parentRunId, String sessionId,
                            AtomicBoolean terminated) {
    }

    private final ConcurrentHashMap<String, RunState> runs = new ConcurrentHashMap<>();
    private final Set<String> activeRuns = ConcurrentHashMap.newKeySet();

    /** Shared registry used by the Quarkus host and the workflow runner. */
    public static WorkflowRunControl shared() {
        return SHARED;
    }

    /**
     * Atomically reserves a run for execution.
     *
     * <p>A resume must use this gate before it reads the journal or releases a
     * stale claim. Otherwise two concurrent resume requests can both observe
     * the same non-active snapshot and execute the same run in parallel.</p>
     *
     * @return true when this caller now owns the run slot; false when another
     *         execution is already active
     */
    public boolean tryActivate(String runId) {
        if (runId == null || runId.isBlank()) return false;
        return activeRuns.add(runId);
    }

    /** Releases the execution slot; safe to call more than once. */
    public void deactivate(String runId) {
        if (runId != null && !runId.isBlank()) {
            activeRuns.remove(runId);
        }
    }

    /** True while this process executes the run. */
    public boolean isActive(String runId) {
        return runId != null && !runId.isBlank() && activeRuns.contains(runId);
    }

    /**
     * Registers a run. Re-registering an existing run preserves its terminated
     * flag and, when the new parent is blank, its existing parent link.
     */
    public void register(String runId, String parentRunId, String sessionId) {
        if (runId == null || runId.isBlank()) return;
        String parent = parentRunId == null ? "" : parentRunId;
        String session = (sessionId == null || sessionId.isBlank()) ? runId : sessionId;
        runs.compute(runId, (key, existing) -> {
            if (existing == null) {
                return new RunState(key, parent, session, new AtomicBoolean(false));
            }
            String effectiveParent = parent.isBlank() ? existing.parentRunId() : parent;
            return new RunState(key, effectiveParent, session, existing.terminated());
        });
    }

    /** True when the run was terminated through this registry. */
    public boolean isTerminated(String runId) {
        if (runId == null || runId.isBlank()) return false;
        RunState state = runs.get(runId);
        return state != null && state.terminated().get();
    }

    /**
     * Marks one run as terminated.
     *
     * @return true when this call changed the state from not-terminated to
     *         terminated; false when the run was already terminated
     */
    public boolean terminate(String runId) {
        if (runId == null || runId.isBlank()) return false;
        RunState state = runs.computeIfAbsent(runId,
                key -> new RunState(key, "", key, new AtomicBoolean(false)));
        return state.terminated().compareAndSet(false, true);
    }

    /**
     * Terminates the root and every known descendant, recursively.
     *
     * @return all affected run IDs, including the root
     */
    public Set<String> terminateTree(String runId) {
        Set<String> affected = new LinkedHashSet<>();
        if (runId == null || runId.isBlank()) return affected;
        Deque<String> queue = new ArrayDeque<>();
        queue.add(runId);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (!affected.add(current)) continue;
            terminate(current);
            queue.addAll(children(current));
        }
        return affected;
    }

    /** Direct children of a run, in registration order (best effort). */
    public Set<String> children(String runId) {
        Set<String> children = new LinkedHashSet<>();
        if (runId == null || runId.isBlank()) return children;
        for (RunState state : runs.values()) {
            if (runId.equals(state.parentRunId())) {
                children.add(state.runId());
            }
        }
        return children;
    }

    /** Parent run ID, or an empty string for a root run. */
    public String parent(String runId) {
        if (runId == null || runId.isBlank()) return "";
        RunState state = runs.get(runId);
        return state == null ? "" : state.parentRunId();
    }

    /** Removes a completed run from the live registry. */
    public void unregister(String runId) {
        if (runId != null && !runId.isBlank()) {
            runs.remove(runId);
        }
    }

    /** Test hook: removes every registration and execution slot. */
    public void clear() {
        runs.clear();
        activeRuns.clear();
    }
}
