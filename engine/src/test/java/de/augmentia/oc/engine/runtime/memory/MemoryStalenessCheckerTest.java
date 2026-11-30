package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.Fact;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryStalenessCheckerTest {

    @TempDir
    Path tempDir;

    @Test
    void factWithoutProvenanceIsNotStale() {
        Fact fact = new Fact("f1", "entity", "relation", "value", Instant.now(), Instant.now(), null, List.of(), 0.8, 0);
        assertThat(MemoryStalenessChecker.isStale(fact)).isFalse();
    }

    @Test
    void factWithDeletedFileIsStale() {
        Fact fact = new Fact("f1", "entity", "relation", "value", Instant.now(), Instant.now(), null,
                List.of("/nonexistent/file.md:1"), 0.8, 0);
        assertThat(MemoryStalenessChecker.isStale(fact)).isTrue();
    }

    @Test
    void factWithValidProvenanceIsNotStale() throws Exception {
        Path file = tempDir.resolve("test.md");
        Files.writeString(file, "# Header\n- entity: relation = value\n");
        Fact fact = new Fact("f1", "entity", "relation", "value", Instant.now(), Instant.now(), null,
                List.of(file.toString() + ":2"), 0.8, 0);
        assertThat(MemoryStalenessChecker.isStale(fact)).isFalse();
    }

    @Test
    void factWithChangedLineIsStale() throws Exception {
        Path file = tempDir.resolve("test.md");
        Files.writeString(file, "# Header\n- other: relation = other_value\n");
        Fact fact = new Fact("f1", "entity", "relation", "value", Instant.now(), Instant.now(), null,
                List.of(file.toString() + ":2"), 0.8, 0);
        assertThat(MemoryStalenessChecker.isStale(fact)).isTrue();
    }

    @Test
    void factWithOutOfRangeLineIsStale() throws Exception {
        Path file = tempDir.resolve("test.md");
        Files.writeString(file, "# Header\n");
        Fact fact = new Fact("f1", "entity", "relation", "value", Instant.now(), Instant.now(), null,
                List.of(file.toString() + ":99"), 0.8, 0);
        assertThat(MemoryStalenessChecker.isStale(fact)).isTrue();
    }

    @Test
    void findStaleReturnsOnlyStaleFacts() throws Exception {
        Path file = tempDir.resolve("test.md");
        Files.writeString(file, "# Header\n- entity: relation = value\n");
        Fact stale = new Fact("f2", "entity", "relation", "value", Instant.now(), Instant.now(), null,
                List.of("/nonexistent/file.md:1"), 0.8, 0);
        Fact fresh = new Fact("f1", "entity", "relation", "value", Instant.now(), Instant.now(), null,
                List.of(file.toString() + ":2"), 0.8, 0);
        List<Fact> staleFacts = MemoryStalenessChecker.findStale(List.of(stale, fresh));
        assertThat(staleFacts).hasSize(1);
        assertThat(staleFacts.get(0).factId()).isEqualTo("f2");
    }
}