package de.augmentia.oc.engine.core.port.runtime;

import de.augmentia.oc.engine.core.model.MemoryPurgeContext;
import de.augmentia.oc.engine.core.model.MemoryScope;

/**
 * Host extension point for purging artifacts that are linked to a memory
 * scope but owned by the host (blobs, caches, provenance projections).
 * Implementations must be idempotent.
 */
@FunctionalInterface
public interface MemoryPurgeHook {

    /**
     * Context-aware entry point. The default delegates to the legacy
     * scope-only method so existing host hooks keep working.
     */
    default void purge(MemoryPurgeContext context) {
        purge(context == null ? MemoryScope.global() : context.scope());
    }

    /** Legacy scope-only entry point. */
    void purge(MemoryScope scope);
}
