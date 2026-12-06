package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryImporterTest {

    @Test
    void parsesCuratedMarkdownIntoScopedFacts() {
        MemoryScope scope = MemoryScope.project("qoc", "alice");
        String markdown = """
                # Rules
                - Quarkus: version = 3.40
                - Quarkus: language = Java
                ignored line
                """;

        List<Fact> facts = MemoryImporter.parse(markdown, scope, "AGENTS.md", 0);

        assertEquals(2, facts.size());
        assertEquals("Quarkus", facts.get(0).entity());
        assertEquals("version", facts.get(0).relation());
        assertEquals(scope, facts.get(0).scope());
        assertTrue(facts.get(0).provenance().get(0).endsWith("#L2"));
    }

    @Test
    void importsIntoStoreAndIsIdempotent() {
        var store = new InMemoryMemoryStore();
        MemoryScope scope = MemoryScope.global();
        String markdown = "- Quarkus: version = 3.40";

        assertEquals(1, MemoryImporter.importMarkdown(store, scope, markdown, "RULES.md", 0));
        assertEquals(1, MemoryImporter.importMarkdown(store, scope, markdown, "RULES.md", 0));

        assertEquals(1, store.query(new MemoryQuery("Quarkus", null, null, null, 10)).size());
    }

    @Test
    void tierZeroExtractionUsesTheDeterministicParser() {
        List<Fact> facts = ExtractionService.extract(
                "- Quarkus: version = 3.40", MemoryScope.global(), "notes", 0);

        assertEquals(1, facts.size());
        assertTrue(ExtractionService.extract(
                "- Quarkus: version = 3.40", MemoryScope.global(), "notes", 1).isEmpty());
    }
}
