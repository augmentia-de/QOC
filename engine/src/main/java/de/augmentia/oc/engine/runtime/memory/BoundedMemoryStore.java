package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryRetirement;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Enforces the host's memory limits without changing the store adapters.
 *
 * <p>{@code maxTier} rejects facts above the configured extraction tier.
 * {@code maxFacts} evicts the oldest active fact of the same scope after a
 * write when the scope exceeds its budget. Limit values {@code <= 0} disable
 * the corresponding check.</p>
 */
public final class BoundedMemoryStore implements MemoryStore {

    private final MemoryStore delegate;
    private final int maxFacts;
    private final int maxTier;

    public BoundedMemoryStore(MemoryStore delegate, int maxFacts, int maxTier) {
        if (delegate == null) throw new IllegalArgumentException("delegate must not be null");
        this.delegate = delegate;
        this.maxFacts = maxFacts;
        this.maxTier = maxTier;
    }

    @Override
    public void upsert(Fact fact) {
        if (fact == null) throw new IllegalArgumentException("fact must not be null");
        if (maxTier >= 0 && fact.tier() > maxTier) {
            throw new IllegalArgumentException("memory tier " + fact.tier()
                    + " exceeds configured max-tier " + maxTier);
        }
        delegate.upsert(fact);
        if (maxFacts > 0) {
            evictIfNeeded(fact.scope(), fact.factId());
        }
    }

    @Override
    public void retire(String factId, String reason, String supersededBy) {
        delegate.retire(factId, reason, supersededBy);
    }

    @Override
    public void retire(String factId, String reason, String supersededBy, MemoryScope scope) {
        delegate.retire(factId, reason, supersededBy, scope);
    }

    @Override
    public void delete(String factId, MemoryScope scope) {
        delegate.delete(factId, scope);
    }

    @Override
    public List<MemoryRetirement> retirements(MemoryScope scope, int limit) {
        return delegate.retirements(scope, limit);
    }

    @Override
    public int deleteAll(MemoryScope scope) {
        return delegate.deleteAll(scope);
    }

    @Override
    public int purgeRetirementsBefore(Instant cutoff, MemoryScope scope) {
        return delegate.purgeRetirementsBefore(cutoff, scope);
    }

    @Override
    public List<MemoryScope> scopes() {
        return delegate.scopes();
    }

    @Override
    public long version() {
        return delegate.version();
    }

    @Override
    public List<Fact> query(MemoryQuery query) {
        return delegate.query(query);
    }

    @Override
    public Optional<Fact> asOf(String entity, String relation, Instant instant) {
        return delegate.asOf(entity, relation, instant);
    }

    @Override
    public Optional<Fact> asOf(String entity, String relation, Instant instant, MemoryScope scope) {
        return delegate.asOf(entity, relation, instant, scope);
    }

    @Override
    public MemoryDiff diff(Instant since) {
        return delegate.diff(since);
    }

    @Override
    public MemoryDiff diff(Instant since, MemoryScope scope) {
        return delegate.diff(since, scope);
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question) {
        return delegate.checkAnswerable(question);
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question, MemoryScope scope) {
        return delegate.checkAnswerable(question, scope);
    }

    private void evictIfNeeded(MemoryScope scope, String currentFactId) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        List<Fact> active = delegate.query(new MemoryQuery(
                null, null, null, null, maxFacts + 1, effectiveScope, false));
        if (active.size() <= maxFacts) return;
        active.stream()
                .filter(fact -> !fact.factId().equals(currentFactId))
                .min(Comparator.comparing(Fact::eventTime).thenComparing(Fact::factId))
                .ifPresent(oldest -> delegate.retire(oldest.factId(), "max-facts", currentFactId,
                        effectiveScope));
    }
}
