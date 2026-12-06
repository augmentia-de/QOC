package de.augmentia.oc.engine.core.port.store;

import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryRetirement;
import de.augmentia.oc.engine.core.model.MemoryScope;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Optional port for semantic long-term memory. Null-safe: a null instance
 * means memory is disabled.
 */
public interface MemoryStore {
    void upsert(Fact fact);

    void retire(String factId, String reason, String supersededBy);

    /**
     * Scoped retirement. Legacy stores that do not implement this overload
     * fall back to the unscoped method; the built-in adapters override it.
     */
    default void retire(String factId, String reason, String supersededBy, MemoryScope scope) {
        retire(factId, reason, supersededBy);
    }

    /**
     * Hard-deletes one fact in the given scope. Intended for GDPR/operator
     * purges; normal lifecycle changes use {@link #retire(String, String, String, MemoryScope)}.
     */
    default void delete(String factId, MemoryScope scope) {
        throw new UnsupportedOperationException("memory delete is not supported by this store");
    }

    /** Retirement audit for one scope, newest first. */
    default List<MemoryRetirement> retirements(MemoryScope scope, int limit) {
        return List.of();
    }

    /** Hard-deletes all facts and retirement records in one scope. */
    default int deleteAll(MemoryScope scope) {
        return 0;
    }

    /** Removes retirement audit entries older than the cutoff. */
    default int purgeRetirementsBefore(java.time.Instant cutoff, MemoryScope scope) {
        return 0;
    }

    /** All scopes currently present in the store, for maintenance jobs. */
    default List<MemoryScope> scopes() {
        return List.of();
    }

    /** Monotonically increasing version; bumps on every upsert/retire. Used for cache invalidation. */
    long version();

    List<Fact> query(MemoryQuery query);

    Optional<Fact> asOf(String entity, String relation, Instant instant);

    /** Scoped historical read; falls back to the legacy implementation. */
    default Optional<Fact> asOf(String entity, String relation, Instant instant, MemoryScope scope) {
        return asOf(entity, relation, instant);
    }

    MemoryDiff diff(Instant since);

    /** Scoped diff; falls back to the legacy implementation. */
    default MemoryDiff diff(Instant since, MemoryScope scope) {
        return diff(since);
    }

    AnswerabilityResult checkAnswerable(String question);

    /** Scoped answerability check; falls back to the legacy implementation. */
    default AnswerabilityResult checkAnswerable(String question, MemoryScope scope) {
        return checkAnswerable(question);
    }
}
