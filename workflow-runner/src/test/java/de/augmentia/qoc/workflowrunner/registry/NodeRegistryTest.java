package de.augmentia.qoc.workflowrunner.registry;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NodeRegistryTest {

    @Test
    void loadsClasspathRegistry() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/registry/node_registry.yaml")) {
            assertNotNull(in, "registry resource must exist");
            NodeRegistry reg = NodeRegistry.load(in);
            assertTrue(reg.size() >= 15, "expected at least 15 nodes, got " + reg.size());
        }
    }

    @Test
    void resolvesAlias() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/registry/node_registry.yaml")) {
            NodeRegistry reg = NodeRegistry.load(in);
            assertEquals("node_test_integrity_snapshot", reg.resolve("test_integrity_snapshot"));
            assertTrue(reg.contains("test_integrity_snapshot"));
            assertTrue(reg.contains("node_test_integrity_snapshot"));
        }
    }

    @Test
    void unknownIdNotContained() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/registry/node_registry.yaml")) {
            NodeRegistry reg = NodeRegistry.load(in);
            assertFalse(reg.contains("does_not_exist"));
        }
    }

    @Test
    void aliasToUnknownThrows() {
        String yaml = "nodes:\n  - id: node_a\n    type: deterministic\naliases:\n  bad: node_missing\n";
        assertThrows(IllegalStateException.class, () -> NodeRegistry.load(new java.io.ByteArrayInputStream(yaml.getBytes())));
    }

    @Test
    void emptyRegistry() {
        NodeRegistry reg = NodeRegistry.empty();
        assertEquals(0, reg.size());
    }
}