package de.augmentia.oc.engine.core.model;

import java.time.Instant;

/** Audit record for a retired memory fact. */
public record MemoryRetirement(
        String retirementId,
        String factId,
        MemoryScope scope,
        String reason,
        String supersededBy,
        Instant retiredAt) {

    public MemoryRetirement {
        if (retirementId == null || retirementId.isBlank()) {
            throw new IllegalArgumentException("retirementId must not be blank");
        }
        if (factId == null || factId.isBlank()) {
            throw new IllegalArgumentException("factId must not be blank");
        }
        if (scope == null) scope = MemoryScope.global();
        if (reason == null) reason = "";
        if (supersededBy == null) supersededBy = "";
        if (retiredAt == null) retiredAt = Instant.now();
    }
}
