package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.testing.InMemoryConversation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ContextBuilderMemoryTest {

    @Test
    void memoryBlockUsesTheConfiguredScopeAndClearsItsCache() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        MemoryScope alice = MemoryScope.project("qoc", "alice");
        MemoryScope bob = MemoryScope.project("qoc", "bob");
        store.upsert(fact("alice-fact", "Quarkus", "version", "3.40", alice));
        store.upsert(fact("bob-fact", "Quarkus", "version", "3.39", bob));

        ContextBuilder builder = new ContextBuilder(new InMemoryConversation(), SkillCatalog.empty());
        builder.setMemoryStore(store);
        builder.setMemoryScope(alice);

        assertThat(builder.memoryBlock("Quarkus"))
                .contains("3.40")
                .doesNotContain("3.39");

        builder.setMemoryScope(bob);

        assertThat(builder.memoryBlock("Quarkus"))
                .contains("3.39")
                .doesNotContain("3.40");
    }

    @Test
    void allRetrievalModeIncludesEveryActiveFact() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        store.upsert(fact("one", "Quarkus", "version", "3.40", MemoryScope.global()));
        store.upsert(fact("two", "Quarkus", "license", "Apache", MemoryScope.global()));
        ContextBuilder builder = new ContextBuilder(new InMemoryConversation(), SkillCatalog.empty());
        builder.setMemoryStore(store);
        builder.setMemoryRetrieval("all");

        assertThat(builder.memoryBlock("Quarkus"))
                .contains("3.40")
                .contains("Apache");
    }

    @Test
    void memoryBlockCanFilterByTags() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        store.upsert(new Fact("java", "Quarkus", "version", "3.40", Instant.now(),
                Instant.now(), null, List.of(), 1.0, 0, MemoryScope.global(), List.of("java")));
        store.upsert(new Fact("license", "Quarkus", "license", "Apache", Instant.now(),
                Instant.now(), null, List.of(), 1.0, 0, MemoryScope.global(), List.of("license")));
        ContextBuilder builder = new ContextBuilder(new InMemoryConversation(), SkillCatalog.empty());
        builder.setMemoryStore(store);
        builder.setMemoryTags(List.of("java"));

        String block = builder.memoryBlock("Quarkus");

        assertThat(block).contains("3.40").doesNotContain("Apache");
    }

    @Test
    void memoryBlockHidesRetiredFacts() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        MemoryScope scope = MemoryScope.global();
        store.upsert(fact("active", "Quarkus", "state", "current", scope));
        store.upsert(fact("old", "Quarkus", "old-state", "old", scope));
        store.retire("old", "superseded", "active");
        ContextBuilder builder = new ContextBuilder(new InMemoryConversation(), SkillCatalog.empty());
        builder.setMemoryStore(store);

        assertThat(builder.memoryBlock("Quarkus"))
                .contains("current")
                .doesNotContain("old");
    }

    private static Fact fact(String id, String entity, String relation, String value, MemoryScope scope) {
        return new Fact(id, entity, relation, value, Instant.now(), Instant.now(), null,
                List.of(), 1.0, 0, scope);
    }
}
