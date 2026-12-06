package de.augmentia.oc.engine.core.model;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryScopeTest {

    @Test
    void normalizesAndBuildsStableStorageIds() {
        MemoryScope scope = new MemoryScope(" acme ", " qoc ", " alice ");

        assertEquals("acme|qoc|alice", scope.key());
        assertEquals("acme|qoc|alice|fact_1", scope.storageId("fact_1"));
        assertFalse(scope.isGlobal());
        assertTrue(MemoryScope.global().isGlobal());
    }

    @Test
    void nullComponentsBecomeEmptyGlobalComponents() {
        MemoryScope scope = new MemoryScope(null, null, null);

        assertTrue(scope.isGlobal());
        assertEquals("||", scope.key());
        assertEquals("|||fact_1", scope.storageId("fact_1"));
    }

    @Test
    void workspaceScopeIsStableAcrossSessions() {
        MemoryScope first = MemoryScope.workspace(Path.of("/tmp/qoc"), "alice");
        MemoryScope second = MemoryScope.workspace(Path.of("/tmp/qoc"), "alice");
        MemoryScope other = MemoryScope.workspace(Path.of("/tmp/other"), "alice");

        assertEquals(first, second);
        assertNotEquals(first, other);
        assertTrue(first.project().startsWith("ws_"));
    }

    @Test
    void rejectsSeparatorAndOversizedComponents() {
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryScope("acme|evil", "qoc", "alice"));
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryScope("acme", "x".repeat(MemoryScope.MAX_LENGTH + 1), "alice"));
        assertThrows(IllegalArgumentException.class, () -> MemoryScope.global().storageId(" "));
    }
}
