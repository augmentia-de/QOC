package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryRetirement;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * In-memory memory store. Facts are keyed by {@link MemoryScope#storageId(String)}
 * so the same logical fact id can exist in different scopes without collision.
 */
public class InMemoryMemoryStore implements MemoryStore {

    private final Map<String, Fact> facts = new ConcurrentHashMap<>();
    private final java.util.List<MemoryRetirement> retirements =
            java.util.Collections.synchronizedList(new ArrayList<>());
    private final java.util.List<Change> changes =
            java.util.Collections.synchronizedList(new ArrayList<>());
    private final java.util.concurrent.atomic.AtomicLong versionCounter = new java.util.concurrent.atomic.AtomicLong(0);

    @Override
    public void upsert(Fact fact) {
        if (fact == null) throw new IllegalArgumentException("fact must not be null");
        Instant now = Instant.now();
        Fact current = facts.get(fact.scope().storageId(fact.factId()));
        if (current != null && !current.equals(fact)) {
            changes.add(new Change(current, now));
        }
        // Retire-on-conflict: retire existing facts with the same scope and
        // (entity, relation) but a different value.
        for (Fact existing : new ArrayList<>(facts.values())) {
            if (!existing.scope().equals(fact.scope())) continue;
            if (!existing.entity().equalsIgnoreCase(fact.entity())
                    || !existing.relation().equalsIgnoreCase(fact.relation())) continue;
            if (existing.scope().storageId(existing.factId())
                    .equals(fact.scope().storageId(fact.factId()))) continue;
            if (String.valueOf(existing.value()).equals(String.valueOf(fact.value()))) continue;
            if (!isActive(existing, now)) continue;
            facts.put(existing.scope().storageId(existing.factId()),
                    new Fact(existing.factId(), existing.entity(), existing.relation(),
                            existing.value(), existing.eventTime(), existing.validFrom(), now,
                            existing.provenance(), existing.confidence(), existing.tier(), existing.scope(),
                            existing.tags()));
            retirements.add(retirement(existing, "conflict", fact.factId(), now));
        }
        facts.put(fact.scope().storageId(fact.factId()), fact);
        versionCounter.incrementAndGet();
    }

    @Override
    public void retire(String factId, String reason, String supersededBy) {
        retire(factId, reason, supersededBy, MemoryScope.global());
    }

    @Override
    public void retire(String factId, String reason, String supersededBy, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        Fact fact = facts.get(effectiveScope.storageId(factId));
        if (fact == null) return;
        Instant retiredAt = Instant.now();
        facts.put(effectiveScope.storageId(factId),
                new Fact(fact.factId(), fact.entity(), fact.relation(), fact.value(),
                        fact.eventTime(), fact.validFrom(), retiredAt, fact.provenance(),
                        fact.confidence(), fact.tier(), fact.scope(), fact.tags()));
        retirements.add(retirement(fact, reason, supersededBy, retiredAt));
        versionCounter.incrementAndGet();
    }

    @Override
    public void delete(String factId, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        if (facts.remove(effectiveScope.storageId(factId)) != null) {
            changes.removeIf(change -> change.fact().scope().equals(effectiveScope)
                    && change.fact().factId().equals(factId));
            versionCounter.incrementAndGet();
        }
    }

    @Override
    public List<MemoryScope> scopes() {
        return facts.values().stream().map(Fact::scope).distinct().toList();
    }

    @Override
    public int purgeRetirementsBefore(Instant cutoff, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int before;
        synchronized (retirements) {
            before = retirements.size();
            retirements.removeIf(retirement -> retirement.scope().equals(effectiveScope)
                    && retirement.retiredAt().isBefore(cutoff));
            return before - retirements.size();
        }
    }

    @Override
    public int deleteAll(MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int removed = 0;
        for (String key : new ArrayList<>(facts.keySet())) {
            Fact fact = facts.get(key);
            if (fact != null && fact.scope().equals(effectiveScope)) {
                facts.remove(key);
                removed++;
            }
        }
        synchronized (retirements) {
            retirements.removeIf(retirement -> retirement.scope().equals(effectiveScope));
        }
        synchronized (changes) {
            changes.removeIf(change -> change.fact().scope().equals(effectiveScope));
        }
        if (removed > 0) versionCounter.incrementAndGet();
        return removed;
    }

    @Override
    public List<MemoryRetirement> retirements(MemoryScope scope, int limit) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 1_000);
        synchronized (retirements) {
            return retirements.stream()
                    .filter(retirement -> retirement.scope().equals(effectiveScope))
                    .sorted(Comparator.comparing(MemoryRetirement::retiredAt).reversed()
                            .thenComparing(MemoryRetirement::retirementId))
                    .limit(effectiveLimit)
                    .toList();
        }
    }

    @Override
    public long version() {
        return versionCounter.get();
    }

    @Override
    public List<Fact> query(MemoryQuery query) {
        MemoryQuery effective = query == null
                ? new MemoryQuery(null, null, null, null, 20)
                : query;
        Instant now = Instant.now();
        Instant asOf = effective.asOf();
        List<Fact> out = new ArrayList<>(facts.values());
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
        return facts.values().stream()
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
        for (Fact fact : facts.values()) {
            if (!fact.scope().equals(effectiveScope)) continue;
            if (fact.eventTime().isAfter(since)) added.add(fact);
            if (fact.validTo() != null && !fact.validTo().equals(Instant.MAX)
                    && fact.validTo().isAfter(since) && fact.validTo().isBefore(now)) {
                retired.add(fact);
            }
        }
        List<Fact> changed;
        synchronized (changes) {
            changed = changes.stream()
                    .filter(change -> change.fact().scope().equals(effectiveScope)
                            && change.changedAt().isAfter(since))
                    .map(Change::fact)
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

    private record Change(Fact fact, Instant changedAt) {}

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
