package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.util.List;

/**
 * Tier-0 deterministic extraction. The current implementation reuses the
 * curated Markdown fact syntax; higher tiers remain opt-in and are not invoked
 * automatically by the engine.
 */
public final class ExtractionService {

    private ExtractionService() {
    }

    public static List<Fact> extract(String text, MemoryScope scope, String source, int tier) {
        if (tier > 0) return List.of();
        return MemoryImporter.parse(text, scope, source, 0);
    }

    public static int extractAndStore(MemoryStore store, MemoryScope scope, String text,
                                      String source, int tier) {
        List<Fact> facts = extract(text, scope, source, tier);
        for (Fact fact : facts) store.upsert(fact);
        MemoryConsolidator.consolidate(store, scope);
        return facts.size();
    }
}
