package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Removes duplicate active facts in a scope.
 *
 * <p>Duplicates are facts with the same normalized entity, relation and value
 * but different fact ids. The winner is chosen by confidence, then tier, then
 * recency. This is a manual/operator operation; normal writes already retire
 * conflicting values.</p>
 */
public final class MemoryConsolidator {

    private MemoryConsolidator() {
    }

    public static ConsolidationReport consolidate(MemoryStore store, MemoryScope scope) {
        if (store == null) return new ConsolidationReport(0, 0);
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        List<Fact> active = store.query(new MemoryQuery(
                null, null, null, null, Integer.MAX_VALUE, effectiveScope, false));
        Map<String, List<Fact>> groups = new LinkedHashMap<>();
        for (Fact fact : active) {
            String key = fact.entity().toLowerCase(Locale.ROOT) + "\u0000"
                    + fact.relation().toLowerCase(Locale.ROOT) + "\u0000"
                    + String.valueOf(fact.value()).toLowerCase(Locale.ROOT) + "\u0000"
                    + String.join(",", fact.tags()).toLowerCase(Locale.ROOT);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(fact);
        }
        int duplicateGroups = 0;
        int retired = 0;
        for (List<Fact> group : groups.values()) {
            if (group.size() < 2) continue;
            duplicateGroups++;
            Fact winner = group.stream().max(Comparator
                    .comparingDouble(Fact::confidence)
                    .thenComparing(fact -> -fact.tier())
                    .thenComparing(Fact::eventTime)
                    .thenComparing(Fact::factId)).orElseThrow();
            for (Fact fact : group) {
                if (fact.factId().equals(winner.factId())) continue;
                store.retire(fact.factId(), "consolidation", winner.factId(), effectiveScope);
                retired++;
            }
        }
        return new ConsolidationReport(duplicateGroups, retired);
    }

    public record ConsolidationReport(int duplicateGroups, int factsRetired) {
        public ConsolidationReport {
            if (duplicateGroups < 0) duplicateGroups = 0;
            if (factsRetired < 0) factsRetired = 0;
        }
    }
}
