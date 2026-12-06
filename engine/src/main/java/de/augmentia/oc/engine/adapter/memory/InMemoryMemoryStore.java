package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryConflictPolicy;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryRetirement;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * In-memory memory store. Facts are keyed by {@link MemoryScope#storageId(String)}
 * so the same logical fact id can exist in different scopes without collision.
 */
public class InMemoryMemoryStore implements MemoryStore {

    private final MemoryStoreState state;
    private final MemoryConflictPolicy conflictPolicy;

    public InMemoryMemoryStore() {
        this(MemoryConflictPolicy.RETIRE_ON_CONFLICT, MemoryStoreState.create());
    }

    public InMemoryMemoryStore(MemoryConflictPolicy conflictPolicy) {
        this(conflictPolicy, MemoryStoreState.create());
    }

    public InMemoryMemoryStore(MemoryConflictPolicy conflictPolicy, MemoryStoreState state) {
        this.conflictPolicy = conflictPolicy == null
                ? MemoryConflictPolicy.RETIRE_ON_CONFLICT : conflictPolicy;
        this.state = state == null ? MemoryStoreState.create() : state;
    }

    /**
     * Creates a store that shares facts, audit history and version with other
     * stores using the same state. The state is JVM-local; use SQL for
     * cross-process multi-instance deployments.
     */
    public static InMemoryMemoryStore shared(MemoryStoreState state) {
        return new InMemoryMemoryStore(MemoryConflictPolicy.RETIRE_ON_CONFLICT, state);
    }

    public static InMemoryMemoryStore shared(MemoryStoreState state, MemoryConflictPolicy policy) {
        return new InMemoryMemoryStore(policy, state);
    }

    public MemoryConflictPolicy conflictPolicy() {
        return conflictPolicy;
    }

    @Override
    public void upsert(Fact fact) {
        if (fact == null) throw new IllegalArgumentException("fact must not be null");
        Instant now = Instant.now();
        Fact current = state.facts.get(fact.scope().storageId(fact.factId()));
        List<Fact> conflicts = new ArrayList<>();
        for (Fact existing : new ArrayList<>(state.facts.values())) {
            if (!existing.scope().equals(fact.scope())) continue;
            if (!existing.entity().equalsIgnoreCase(fact.entity())
                    || !existing.relation().equalsIgnoreCase(fact.relation())) continue;
            if (existing.scope().storageId(existing.factId())
                    .equals(fact.scope().storageId(fact.factId()))) continue;
            if (String.valueOf(existing.value()).equals(String.valueOf(fact.value()))) continue;
            if (!isActive(existing, now)) continue;
            conflicts.add(existing);
        }
        if (conflictPolicy == MemoryConflictPolicy.REJECT && !conflicts.isEmpty()) {
            throw new IllegalArgumentException("memory conflict for " + fact.entity()
                    + "/" + fact.relation() + "; policy is " + conflictPolicy);
        }
        if (current != null && !current.equals(fact)) {
            state.changes.add(new MemoryStoreState.Change(current, now));
        }
        if (conflictPolicy == MemoryConflictPolicy.RETIRE_ON_CONFLICT) {
            for (Fact existing : conflicts) {
                state.facts.put(existing.scope().storageId(existing.factId()),
                        new Fact(existing.factId(), existing.entity(), existing.relation(),
                                existing.value(), existing.eventTime(), existing.validFrom(), now,
                                existing.provenance(), existing.confidence(), existing.tier(),
                                existing.scope(), existing.tags()));
                state.retirements.add(retirement(existing, "conflict", fact.factId(), now));
            }
        }
        state.facts.put(fact.scope().storageId(fact.factId()), fact);
        state.version.incrementAndGet();
    }

    @Override
    public void retire(String factId, String reason, String supersededBy) {
        retire(factId, reason, supersededBy, MemoryScope.global());
    }

    @Override
    public void retire(String factId, String reason, String supersededBy, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        Fact fact = state.facts.get(effectiveScope.storageId(factId));
        if (fact == null) return;
        Instant retiredAt = Instant.now();
        state.facts.put(effectiveScope.storageId(factId),
                new Fact(fact.factId(), fact.entity(), fact.relation(), fact.value(),
                        fact.eventTime(), fact.validFrom(), retiredAt, fact.provenance(),
                        fact.confidence(), fact.tier(), fact.scope(), fact.tags()));
        state.retirements.add(retirement(fact, reason, supersededBy, retiredAt));
        state.version.incrementAndGet();
    }

    @Override
    public void delete(String factId, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        if (state.facts.remove(effectiveScope.storageId(factId)) != null) {
            state.changes.removeIf(change -> change.fact().scope().equals(effectiveScope)
                    && change.fact().factId().equals(factId));
            state.version.incrementAndGet();
        }
    }

    @Override
    public List<MemoryScope> scopes() {
        return state.facts.values().stream().map(Fact::scope).distinct().toList();
    }

    @Override
    public int purgeRetirementsBefore(Instant cutoff, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int before;
        synchronized (state.retirements) {
            before = state.retirements.size();
            state.retirements.removeIf(retirement -> retirement.scope().equals(effectiveScope)
                    && retirement.retiredAt().isBefore(cutoff));
            return before - state.retirements.size();
        }
    }

    @Override
    public int deleteAll(MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int removed = 0;
        for (String key : new ArrayList<>(state.facts.keySet())) {
            Fact fact = state.facts.get(key);
            if (fact != null && fact.scope().equals(effectiveScope)) {
                state.facts.remove(key);
                removed++;
            }
        }
        synchronized (state.retirements) {
            state.retirements.removeIf(retirement -> retirement.scope().equals(effectiveScope));
        }
        synchronized (state.changes) {
            state.changes.removeIf(change -> change.fact().scope().equals(effectiveScope));
        }
        if (removed > 0) state.version.incrementAndGet();
        return removed;
    }

    @Override
    public List<MemoryRetirement> retirements(MemoryScope scope, int limit) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 1_000);
        synchronized (state.retirements) {
            return state.retirements.stream()
                    .filter(retirement -> retirement.scope().equals(effectiveScope))
                    .sorted(Comparator.comparing(MemoryRetirement::retiredAt).reversed()
                            .thenComparing(MemoryRetirement::retirementId))
                    .limit(effectiveLimit)
                    .toList();
        }
    }

    @Override
    public long version() {
        return state.version.get();
    }

    @Override
    public List<Fact> query(MemoryQuery query) {
        MemoryQuery effective = query == null
                ? new MemoryQuery(null, null, null, null, 20)
                : query;
        Instant now = Instant.now();
        Instant asOf = effective.asOf();
        List<Fact> out = new ArrayList<>(state.facts.values());
        out = out.stream()
                .filter(fact -> fact.scope().equals(effective.scope()))
                .filter(fact -> asOf != null
                        ? isAt(fact, asOf)
                        : (effective.includeRetired() || isActive(fact, now)))
                .filter(fact -> effective.entity() == null || effective.entity().isBlank()
                        || fact.entity().equalsIgnoreCase(effective.entity()))
                .filter(fact -> effective.relation() == null || effective.relation().isBlank()
                        || fact.relation().equalsIgnoreCase(effective.relation()))
                .filter(fact -> effective.text() == null || effective.text().isBlank()
                        || (fact.entity() + " " + fact.relation() + " " + fact.value())
                        .toLowerCase().contains(effective.text().toLowerCase()))
                .sorted(Comparator.comparing(Fact::eventTime).reversed().thenComparing(Fact::factId))
                .limit(effective.limit())
                .collect(Collectors.toList());
        return List.copyOf(out);
    }

    @Override
    public java.util.Optional<Fact> asOf(String entity, String relation, Instant instant) {
        return asOf(entity, relation, instant, MemoryScope.global());
    }

    @Override
    public java.util.Optional<Fact> asOf(String entity, String relation, Instant instant, MemoryScope scope) {
        if (entity == null || relation == null || instant == null) return java.util.Optional.empty();
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        return state.facts.values().stream()
                .filter(fact -> fact.scope().equals(effectiveScope))
                .filter(fact -> fact.entity().equalsIgnoreCase(entity)
                        && fact.relation().equalsIgnoreCase(relation))
                .filter(fact -> isAt(fact, instant))
                .sorted(Comparator.comparing(Fact::validFrom).reversed()
                        .thenComparing(Comparator.comparing(Fact::eventTime).reversed())
                        .thenComparing(Fact::factId))
                .findFirst();
    }

    @Override
    public MemoryDiff diff(Instant since) {
        return diff(since, MemoryScope.global());
    }

    @Override
    public MemoryDiff diff(Instant since, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        Instant now = Instant.now();
        List<Fact> added = new ArrayList<>();
        List<Fact> retired = new ArrayList<>();
        for (Fact fact : state.facts.values()) {
            if (!fact.scope().equals(effectiveScope)) continue;
            if (fact.eventTime().isAfter(since)) added.add(fact);
            if (fact.validTo() != null && !fact.validTo().equals(Instant.MAX)
                    && fact.validTo().isAfter(since) && fact.validTo().isBefore(now)) {
                retired.add(fact);
            }
        }
        List<Fact> changed;
        synchronized (state.changes) {
            changed = state.changes.stream()
                    .filter(change -> change.fact().scope().equals(effectiveScope)
                            && change.changedAt().isAfter(since))
                    .map(MemoryStoreState.Change::fact)
                    .toList();
        }
        return new MemoryDiff(since, added, retired, changed);
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question) {
        return checkAnswerable(question, MemoryScope.global());
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question, MemoryScope scope) {
        if (question == null || question.isBlank()) {
            return new AnswerabilityResult(true, List.of(), List.of(), "");
        }
        List<Fact> facts = query(new MemoryQuery(null, null, null, null, 1_000,
                scope == null ? MemoryScope.global() : scope, false));
        String[] tokens = question.toLowerCase().split("\\W+");
        List<String> entities = facts.stream().map(Fact::entity).distinct().collect(Collectors.toList());
        List<String> missing = new ArrayList<>();
        for (String token : tokens) {
            if (token.length() < 3) continue;
            boolean found = entities.stream().anyMatch(entity -> entity.toLowerCase().contains(token));
            if (!found) missing.add(token);
        }
        boolean answerable = !facts.isEmpty() && missing.size() < tokens.length;
        return new AnswerabilityResult(answerable, missing, List.of(),
                answerable ? "" : "insufficient facts");
    }

    private static MemoryRetirement retirement(Fact fact, String reason, String supersededBy, Instant at) {
        return new MemoryRetirement("ret_" + java.util.UUID.randomUUID().toString().replace("-", ""),
                fact.factId(), fact.scope(), reason, supersededBy, at);
    }

    private static boolean isActive(Fact fact, Instant now) {
        return !fact.validFrom().isAfter(now)
                && (fact.validTo() == null || fact.validTo().equals(Instant.MAX)
                || fact.validTo().isAfter(now));
    }

    private static boolean isAt(Fact fact, Instant instant) {
        return !fact.validFrom().isAfter(instant)
                && (fact.validTo() == null || fact.validTo().equals(Instant.MAX)
                || !fact.validTo().isBefore(instant));
    }
}
