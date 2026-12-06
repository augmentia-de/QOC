package de.augmentia.oc.engine.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A temporal fact in the semantic memory. New facts retire older ones
 * (retire, not delete); {@code as_of} reads historical state.
 */
public record Fact(
        String factId,
        String entity,
        String relation,
        Object value,
        Instant eventTime,
        Instant validFrom,
        Instant validTo,
        List<String> provenance,
        double confidence,
        int tier,
        MemoryScope scope,
        List<String> tags) {

    /** Backwards-compatible constructor using the global memory scope. */
    public Fact(String factId, String entity, String relation, Object value, Instant eventTime,
                Instant validFrom, Instant validTo, List<String> provenance, double confidence, int tier) {
        this(factId, entity, relation, value, eventTime, validFrom, validTo,
                provenance, confidence, tier, MemoryScope.global(), List.of());
    }

    /** Backwards-compatible constructor without tags. */
    public Fact(String factId, String entity, String relation, Object value, Instant eventTime,
                Instant validFrom, Instant validTo, List<String> provenance, double confidence,
                int tier, MemoryScope scope) {
        this(factId, entity, relation, value, eventTime, validFrom, validTo,
                provenance, confidence, tier, scope, List.of());
    }

    public Fact {
        Objects.requireNonNull(factId, "factId");
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(relation, "relation");
        if (eventTime == null) eventTime = Instant.now();
        if (validFrom == null) validFrom = eventTime;
        if (validTo == null) validTo = Instant.MAX;
        provenance = provenance == null ? List.of() : List.copyOf(provenance);
        if (confidence < 0) confidence = 0;
        if (confidence > 1) confidence = 1;
        if (tier < 0) tier = 0;
        if (scope == null) scope = MemoryScope.global();
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    public boolean isRetired() {
        return validTo != null && validTo.isBefore(Instant.now());
    }
}
