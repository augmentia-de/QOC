package de.augmentia.qoc.workflowrunner.registry;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NodeTypeCatalogTest {

    private static NodeDescriptor descriptor(String id, String handler, boolean enabled) {
        return new NodeDescriptor(id, "deterministic", id, "", null, null, null,
                List.of(), handler, Map.of(), List.of(), 1, enabled, false);
    }

    @Test
    void missingHandlersReportsEnabledDescriptorsOnly() {
        NodeRegistry registry = NodeRegistry.empty();
        registry.register(descriptor("node_enabled", "rest_call", true), false);
        registry.register(descriptor("node_disabled", "missing_handler", false), false);

        NodeTypeCatalog catalog = new NodeTypeCatalog(registry);
        var missing = catalog.missingHandlers(Set.of("rest_call"));

        assertTrue(missing.isEmpty(), "disabled descriptors must not be reported: " + missing);
    }

    @Test
    void missingHandlersReportsUnknownEnabledHandler() {
        NodeRegistry registry = NodeRegistry.empty();
        registry.register(descriptor("node_unknown", "does_not_exist", true), false);

        NodeTypeCatalog catalog = new NodeTypeCatalog(registry);
        var missing = catalog.missingHandlers(Set.of("rest_call"));

        assertEquals(1, missing.size());
        assertTrue(missing.get(0).contains("does_not_exist"));
    }
}
