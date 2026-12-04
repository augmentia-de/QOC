package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NodeTypesResourceTest {

    @AfterEach
    void clearCatalog() {
        GraphCompiler.useNodeCatalog(null);
    }

    @Test
    void exposesDescriptorFieldsAndReloads(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_custom
                    handler: node_http_request
                    displayName: Custom
                    defaults:
                      args:
                        method: GET
                """, StandardCharsets.UTF_8);

        NodeTypeCatalogService service = new NodeTypeCatalogService();
        service.factoryDataDir = dir.toString();
        service.store = new InMemoryWorkflowStore();

        NodeTypesResource resource = new NodeTypesResource();
        resource.catalogService = service;

        Response listing = resource.nodeTypes();
        assertEquals(200, listing.getStatus());
        Map<?, ?> body = (Map<?, ?>) listing.getEntity();
        List<?> data = (List<?>) body.get("data");
        assertTrue(data.stream().anyMatch(item -> "node_custom".equals(((Map<?, ?>) item).get("id"))));
        Map<?, ?> custom = (Map<?, ?>) data.stream()
                .filter(item -> "node_custom".equals(((Map<?, ?>) item).get("id")))
                .findFirst().orElseThrow();
        assertEquals("node_http_request", custom.get("handler"));
        assertNotNull(custom.get("defaults"));

        Response reload = resource.reload("warn");
        assertEquals(200, reload.getStatus());
        assertTrue(Boolean.TRUE.equals(((Map<?, ?>) reload.getEntity()).get("reloaded")));
    }
}
