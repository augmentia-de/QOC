package de.augmentia.oc.engine.core.port.runtime;

import de.augmentia.oc.engine.core.model.MemoryScope;

/**
 * Host extension point for purging artifacts that are linked to a memory
 * scope but owned by the host (blobs, caches, provenance projections).
 * Implementations must be idempotent.
 */
@FunctionalInterface
public interface MemoryPurgeHook {
    void purge(MemoryScope scope);
}
