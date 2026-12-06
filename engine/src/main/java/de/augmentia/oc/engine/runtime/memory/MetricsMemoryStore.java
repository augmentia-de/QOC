package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryRetirement;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.runtime.MetricsPort;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Counts memory operations through the host's MetricsPort. */
public final class MetricsMemoryStore implements MemoryStore {

    private final MemoryStore delegate;
    private final MetricsPort metrics;

    public MetricsMemoryStore(MemoryStore delegate, MetricsPort metrics) {
        if (delegate == null) throw new IllegalArgumentException("delegate must not be null");
        this.delegate = delegate;
        this.metrics = metrics;
    }

    @Override
    public void upsert(Fact fact) {
        delegate.upsert(fact);
        count("memory.upsert");
    }

    @Override
    public void retire(String factId, String reason, String supersededBy) {
        delegate.retire(factId, reason, supersededBy);
        count("memory.retire");
    }

    @Override
    public void retire(String factId, String reason, String supersededBy, MemoryScope scope) {
        delegate.retire(factId, reason, supersededBy, scope);
        count("memory.retire");
    }

    @Override
    public long version() {
        return delegate.version();
    }

    @Override
    public List<Fact> query(MemoryQuery query) {
        List<Fact> result = delegate.query(query);
        count("memory.query");
        metrics.observe("memory.query.results", result.size(), Map.of());
        return result;
    }

    @Override
    public Optional<Fact> asOf(String entity, String relation, Instant instant) {
        count("memory.asOf");
        return delegate.asOf(entity, relation, instant);
    }

    @Override
    public Optional<Fact> asOf(String entity, String relation, Instant instant, MemoryScope scope) {
        count("memory.asOf");
        return delegate.asOf(entity, relation, instant, scope);
    }

    @Override
    public MemoryDiff diff(Instant since) {
        count("memory.diff");
        return delegate.diff(since);
    }

    @Override
    public MemoryDiff diff(Instant since, MemoryScope scope) {
        count("memory.diff");
        return delegate.diff(since, scope);
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question) {
        count("memory.answerable");
        return delegate.checkAnswerable(question);
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question, MemoryScope scope) {
        count("memory.answerable");
        return delegate.checkAnswerable(question, scope);
    }

    @Override
    public void delete(String factId, MemoryScope scope) {
        delegate.delete(factId, scope);
        count("memory.delete");
    }

    @Override
    public List<MemoryRetirement> retirements(MemoryScope scope, int limit) {
        count("memory.retirements");
        return delegate.retirements(scope, limit);
    }

    @Override
    public int deleteAll(MemoryScope scope) {
        int deleted = delegate.deleteAll(scope);
        count("memory.deleteAll");
        return deleted;
    }

    @Override
    public int purgeRetirementsBefore(Instant cutoff, MemoryScope scope) {
        int deleted = delegate.purgeRetirementsBefore(cutoff, scope);
        count("memory.purgeRetirements");
        return deleted;
    }

    @Override
    public List<MemoryScope> scopes() {
        return delegate.scopes();
    }

    private void count(String name) {
        if (metrics != null) metrics.count(name);
    }
}
