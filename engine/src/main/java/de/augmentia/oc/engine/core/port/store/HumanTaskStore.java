package de.augmentia.oc.engine.core.port.store;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.model.Option;

import java.time.Instant;
import java.util.List;

/**
 * Durable persistence for workflow HITL tasks. The journal remains the source
 * of truth for the run; this store is the operator-facing read model.
 */
public interface HumanTaskStore {

    void upsert(HumanTask task);

    Option<HumanTask> find(String id);

    Option<HumanTask> findOpen(String runId, String nodeId);

    List<HumanTask> listOpen();

    boolean decide(String id, String decision, String feedback, Instant at);

    boolean expire(String id, Instant at);

    void cancelForRun(String runId);

    int deleteResolvedBefore(Instant cutoff);

    /** Removes all human tasks for a deleted session/run. */
    default void deleteBySession(String sessionId) { }
}
