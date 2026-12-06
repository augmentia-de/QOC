package de.augmentia.oc.engine.core.model;

import java.time.Instant;

/**
 * Query for temporal memory facts.
 *
 * <p>{@code includeRetired} defaults to {@code false}: normal reads only see
 * facts that are valid now (or at {@code asOf}). Set it explicitly for audit
 * and history views.</p>
 */
public record MemoryQuery(
        String entity,
        String relation,
        Instant asOf,
        String text,
        int limit,
        MemoryScope scope,
        boolean includeRetired) {

    /** Backwards-compatible query for the global scope without retired facts. */
    public MemoryQuery(String entity, String relation, Instant asOf, String text, int limit) {
        this(entity, relation, asOf, text, limit, MemoryScope.global(), false);
    }

    /** Query for an explicit scope without retired facts. */
    public MemoryQuery(String entity, String relation, Instant asOf, String text, int limit,
                       MemoryScope scope) {
        this(entity, relation, asOf, text, limit, scope, false);
    }

    public MemoryQuery {
        if (limit <= 0) limit = 20;
        if (scope == null) scope = MemoryScope.global();
    }
}
