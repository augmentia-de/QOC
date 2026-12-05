package de.augmentia.oc.engine.http;

import com.sun.net.httpserver.HttpServer;
import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end execution of the utility presets in the module that actually
 * contains their handlers ({@code workflow-runner-utils}).
 */
class NodePresetExecutionTest {

    @BeforeEach
    void allowPrivateTestEndpoints() {
        System.setProperty("engine.http.egress.allow-private", "true");
    }

    @AfterEach
    void clearEgressOverride() {
        System.clearProperty("engine.http.egress.allow-private");
    }

    private static WorkflowDefinition.Node node(String type, Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, null);
        return new WorkflowDefinition.Node("n1", type, new WorkflowDefinition.Point(0, 0), data);
    }

    private static WorkflowDefinition def(WorkflowDefinition.Node node) {
        return new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(node), List.of(), List.of(), "owner", "");
    }

    @Test
    void httpPresetExecutesThroughNodeHttpRequest(@TempDir Path dir) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/json", exchange -> {
            byte[] body = "{\"status\":\"OK\",\"value\":42}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/json";
            Path registries = Files.createDirectories(dir.resolve("registries"));
            Files.writeString(registries.resolve("node_registry.yaml"), """
                    nodes:
                      - id: node_http_json_request
                        handler: node_http_request
                        defaults:
                          args:
                            url: %s
                            method: GET
                            retries: 0
                            timeout_seconds: 5
                    """.formatted(url), StandardCharsets.UTF_8);

            NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), null);
            DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                    null, null, null, null,
                    de.augmentia.oc.engine.core.model.Principal.anonymous(),
                    "test", "start", catalog);

            WorkflowDefinition.Node n = node("node_http_json_request", Map.of());
            NodeResult result = dispatcher.dispatch(n, def(n), new WorkflowContext(), "input");

            assertEquals(NodeResult.Status.COMPLETED, result.status());
            assertEquals("SUCCESS", result.structured().get("status"));
            assertEquals(200, result.structured().get("http_status"));
            assertTrue(result.structured().get("response_json") instanceof Map<?, ?>);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpPresetIsBlockedByDefault(@TempDir Path dir) throws Exception {
        System.clearProperty("engine.http.egress.allow-private");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/json", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/json";
            Path registries = Files.createDirectories(dir.resolve("registries"));
            Files.writeString(registries.resolve("node_registry.yaml"), """
                    nodes:
                      - id: node_http_json_request
                        handler: node_http_request
                        defaults:
                          args:
                            url: %s
                            method: GET
                    """.formatted(url), StandardCharsets.UTF_8);

            NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), null);
            DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                    null, null, null, null,
                    de.augmentia.oc.engine.core.model.Principal.anonymous(),
                    "test", "start", catalog);

            WorkflowDefinition.Node n = node("node_http_json_request", Map.of());
            NodeResult result = dispatcher.dispatch(n, def(n), new WorkflowContext(), "input");

            assertEquals(NodeResult.Status.COMPLETED, result.status());
            assertEquals("EGRESS_BLOCKED", result.structured().get("status"));
            assertEquals(de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                    result.globalStatus());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void jsonExtractPresetWritesOutputAndState(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_json_extract_status
                    handler: node_json_extract
                    defaults:
                      args:
                        jsonPath: status
                        outputKey: status
                        stateKey: lastStatus
                """, StandardCharsets.UTF_8);

        NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), null);
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                null, null, null, null,
                de.augmentia.oc.engine.core.model.Principal.anonymous(),
                "test", "start", catalog);

        WorkflowContext ctx = new WorkflowContext();
        WorkflowDefinition.Node n = node("node_json_extract_status",
                Map.of("data", "{\"status\":\"OK\"}"));
        NodeResult result = dispatcher.dispatch(n, def(n), ctx, "input");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("OK", result.structured().get("value"));
        assertEquals("OK", ctx.getState("lastStatus"));
    }
}
