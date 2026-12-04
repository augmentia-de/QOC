package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NodeTypeCatalogServiceTest {

    @AfterEach
    void clearCatalog() {
        GraphCompiler.useNodeCatalog(null);
    }

    private static void writeRegistry(Path dir, String body) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), body, StandardCharsets.UTF_8);
    }

    private static WorkflowDefinition workflow(String type) {
        WorkflowDefinition.NodeData empty = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", Map.of(), null);
        WorkflowDefinition.NodeData node = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", Map.of("url", "http://localhost"), null);
        return new WorkflowDefinition("wf-test", "wf-test", "1.0", "draft",
                List.of(
                        new WorkflowDefinition.Node("start", "start",
                                new WorkflowDefinition.Point(0, 0), empty),
                        new WorkflowDefinition.Node("http", type,
                                new WorkflowDefinition.Point(10, 0), node),
                        new WorkflowDefinition.Node("end", "end",
                                new WorkflowDefinition.Point(20, 0), empty)),
                List.of(
                        new WorkflowDefinition.Edge("e1", "start", "http", null, null),
                        new WorkflowDefinition.Edge("e2", "http", "end", null, null)),
                List.of(), "owner", "");
    }

    @Test
    void strictReloadRejectsRemovedTypeUsedByStoredWorkflow(@TempDir Path dir) throws Exception {
        writeRegistry(dir, """
                nodes:
                  - id: node_http_request
                    handler: node_http_request
                """);
        NodeTypeCatalogService service = new NodeTypeCatalogService();
        service.factoryDataDir = dir.toString();
        service.store = new InMemoryWorkflowStore();
        service.store.save("wf-test", workflow("node_http_request"));

        assertEquals(1, service.current().size());

        writeRegistry(dir, """
                nodes:
                  - id: node_new
                    handler: node_http_request
                """);
        NodeTypeCatalogService.ReloadResult rejected = service.reload(true);

        assertFalse(rejected.reloaded());
        assertTrue(rejected.conflicts().stream().anyMatch(c -> c.contains("node_http_request")),
                () -> String.join("; ", rejected.conflicts()));
        assertTrue(service.current().contains("node_http_request"));
        assertFalse(service.current().contains("node_new"));

        NodeTypeCatalogService.ReloadResult warned = service.reload(false);
        assertTrue(warned.reloaded());
        assertFalse(warned.conflicts().isEmpty());
        assertTrue(service.current().contains("node_new"));
        assertFalse(service.current().contains("node_http_request"));
    }
}
