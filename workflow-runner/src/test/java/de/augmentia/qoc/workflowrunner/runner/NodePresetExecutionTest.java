package de.augmentia.qoc.workflowrunner.runner;

import com.sun.net.httpserver.HttpServer;
import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Executes configured presets end-to-end through the real handler map:
 * a REST preset uses {@code rest_call}, an MCP preset uses the built-in
 * {@code hash_checker}. No JAR, no new Java handler.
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
    void restPresetExecutesThroughRestCallHandler(@TempDir Path dir) throws Exception {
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
                      - id: node_rest_json_request
                        handler: rest_call
                        defaults:
                          args:
                            url: %s
                            method: POST
                            body: '{"amount":1}'
                    """.formatted(url), StandardCharsets.UTF_8);

            NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), null);
            DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                    null, null, null, null,
                    de.augmentia.oc.engine.core.model.Principal.anonymous(),
                    "test", "start", catalog);

            WorkflowDefinition.Node n = node("node_rest_json_request", Map.of());
            NodeResult result = dispatcher.dispatch(n, def(n), new WorkflowContext(), "input");

            assertEquals(NodeResult.Status.COMPLETED, result.status());
            assertEquals(200, result.structured().get("status"));
            assertTrue(result.structured().get("body") instanceof Map<?, ?>);
            assertEquals("OK", ((Map<?, ?>) result.structured().get("body")).get("status"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void mcpPresetExecutesBuiltinHashChecker(@TempDir Path dir) throws Exception {
        String content = "preset hash";
        Path file = dir.resolve("hash.txt");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        String expected = sha256(content);
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_mcp_builtin_hash_check
                    handler: mcp_call
                    defaults:
                      mcpServer: builtin
                      mcpTool: hash_checker
                      args:
                        file: hash.txt
                """, StandardCharsets.UTF_8);

        NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), null);
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
                null, null, null, null,
                de.augmentia.oc.engine.core.model.Principal.anonymous(),
                "test", "start", catalog);

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("work_dir", dir.toString());
        args.put("expected_hash", expected);
        WorkflowDefinition.Node n = node("node_mcp_builtin_hash_check", args);
        NodeResult result = dispatcher.dispatch(n, def(n), new WorkflowContext(), "input");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("STABLE", result.structured().get("status"));
        assertEquals(expected, result.structured().get("hash"));
    }

    @Test
    void restPresetIsBlockedByDefault(@TempDir Path dir) throws Exception {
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
                      - id: node_rest_json_request
                        handler: rest_call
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

            WorkflowDefinition.Node n = node("node_rest_json_request", Map.of());
            NodeResult result = dispatcher.dispatch(n, def(n), new WorkflowContext(), "input");

            assertEquals(NodeResult.Status.COMPLETED, result.status());
            assertEquals("EGRESS_BLOCKED", result.structured().get("status"));
            assertEquals(de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                    result.globalStatus());
        } finally {
            server.stop(0);
        }
    }

    private static String sha256(String content) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(content.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
