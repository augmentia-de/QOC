package de.augmentia.oc.engine.core.model;

import java.util.List;

/**
 * Context passed to host purge hooks before/after a scoped memory purge.
 * The facts are captured before deletion so hooks can resolve session-scoped
 * artifacts from provenance entries.
 */
public record MemoryPurgeContext(MemoryScope scope, List<Fact> facts) {

    public MemoryPurgeContext {
        if (scope == null) scope = MemoryScope.global();
        facts = facts == null ? List.of() : List.copyOf(facts);
    }

    public MemoryPurgeContext(MemoryScope scope) {
        this(scope, List.of());
    }
}
