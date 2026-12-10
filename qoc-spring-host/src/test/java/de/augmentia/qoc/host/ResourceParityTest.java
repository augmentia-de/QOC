package de.augmentia.qoc.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.host.legacy.JaxRsHandlerAdapter;
import de.augmentia.qoc.host.legacy.JaxRsHandlerMapping;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Parity harness for the Strangler Fig port: the same request goes to the
 * native Spring controller (through the servlet) and to the legacy JAX-RS
 * resource (through the bridge, bypassing the servlet precedence). Status,
 * content type and JSON body must be identical.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ResourceParityTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JaxRsHandlerMapping legacyMapping;

    @Autowired
    JaxRsHandlerAdapter legacyAdapter;

    @Autowired
    ObjectMapper json;

    /** The legacy principal the servlet security filter sets for a local-mode request. */
    @Autowired
    de.augmentia.oc.engine.http.security.PrincipalContext legacyPrincipal;

    @Test
    void testServiceDecrementGetHasTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/test/decrement", null, Map.of("value", "10"));
    }

    @Test
    void testServiceDecrementPostHasTheSameContract() throws Exception {
        assertJsonParity("POST", "/api/test/decrement", "{\"value\":4}", Map.of());
    }

    @Test
    void schemaValidationHasTheSameContract() throws Exception {
        assertJsonParity("POST", "/api/schema/validate",
                "{\"schema\":{\"type\":\"object\",\"properties\":{\"a\":{\"type\":\"string\"}}}}", Map.of());
    }

    @Test
    void nodeTypesHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/node-types", null, Map.of());
    }

    @Test
    void catalogEndpointsHaveTheSameContract() throws Exception {
        for (String path : new String[]{"/api/tool", "/api/a2a", "/api/skill", "/api/model",
                "/api/provider", "/api/integration", "/api/credential", "/api/workspace"}) {
            assertJsonParity("GET", path, null, Map.of());
        }
    }

    @Test
    void agentStoreEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/agents", null, Map.of());
        assertJsonParity("GET", "/api/agents/build", null, Map.of());
        assertJsonParity("POST", "/api/agents/permission-check",
                "{\"id\":\"x\",\"name\":\"x\",\"tools\":[\"shell\",\"read\"]}", Map.of());
    }

    @Test
    void workspaceFileEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/files", null, Map.of("path", "."));
        assertJsonParity("GET", "/api/file", null, Map.of("path", "pom.xml"));
    }

    @Test
    void workflowEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/workflows", null, Map.of());
        assertJsonParity("GET", "/api/workflows/runs", null, Map.of());
        assertJsonParity("GET", "/api/hitl/tasks", null, Map.of());
        assertJsonParity("POST", "/api/workflows/validate",
                "{\"id\":\"wf-x\",\"name\":\"x\",\"nodes\":[],\"edges\":[]}", Map.of());
    }

    @Test
    void teamEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/teams", null, Map.of());
        assertJsonParity("GET", "/api/teams/agents", null, Map.of());
        assertJsonParity("GET", "/api/teams/packs/unknown", null, Map.of());
    }

    @Test
    void memoryEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/memory/facts", null, Map.of());
        assertJsonParity("GET", "/api/memory/export", null, Map.of());
        assertJsonParity("GET", "/api/memory/retirements", null, Map.of());
    }

    @Test
    void sessionEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/session", null, Map.of());
        String sessionBody = mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post("/api/session").contentType(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(sessionBody).path("id").asText();
        try {
            assertJsonParity("GET", "/api/session/" + id, null, Map.of());
            assertJsonParity("GET", "/api/session/" + id + "/running", null, Map.of());
            assertJsonParity("GET", "/api/session/" + id + "/todo", null, Map.of());
            assertJsonParity("GET", "/api/session/" + id + "/tree", null, Map.of());
        } finally {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .delete("/api/session/" + id));
        }
    }

    @Test
    void mcpEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/mcp", null, Map.of());
        assertJsonParity("GET", "/api/mcp/unknown/status", null, Map.of());
        assertJsonParity("GET", "/api/mcp-client/tools", null, Map.of());
        assertJsonParity("GET", "/api/mcp-client/servers", null, Map.of());
        assertJsonParity("POST", "/mcp", "{\"id\":1,\"method\":\"initialize\"}", Map.of());
        assertJsonParity("POST", "/mcp", "{\"id\":2,\"method\":\"tools/list\"}", Map.of());
    }

    @Test
    void adminEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/health/live", null, Map.of());
        assertJsonParity("GET", "/api/admin/ping", null, Map.of());
        assertJsonParity("GET", "/api/location", null, Map.of());
    }

    @Test
    void a2aAgentDiscoveryHasTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/a2a/agents", null, Map.of());
    }

    @Test
    void agentEndpointsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/agent", null, Map.of());
        assertJsonParity("GET", "/api/agent/build", null, Map.of());
    }

    @Test
    void sessionTaskEndpointsHaveTheSameContract() throws Exception {
        String sessionBody = mvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post("/api/session").contentType(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(sessionBody).path("id").asText();
        try {
            assertJsonParity("GET", "/api/session/" + id + "/processes", null, Map.of());
            assertJsonParity("GET", "/api/session/" + id + "/tasks", null, Map.of());
            assertJsonParity("POST", "/api/session/" + id + "/processes/unknown/kill", null, Map.of());
            assertJsonParity("POST", "/api/session/" + id + "/tasks/unknown/cancel", null, Map.of());
        } finally {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .delete("/api/session/" + id));
        }
    }

    @Test
    void hitlSummaryHasTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/hitl/summary", null, Map.of());
    }

    @Test
    void hitlPermissionsHaveTheSameContract() throws Exception {
        assertJsonParity("GET", "/api/hitl/permissions", null, Map.of());
    }

    // ------------------------------------------------------------------

    private void assertJsonParity(String method, String path, String body,
            Map<String, String> parameters) throws Exception {
        var nativeRequest = request(org.springframework.http.HttpMethod.valueOf(method), path);
        parameters.forEach(nativeRequest::param);
        if (body != null) {
            nativeRequest.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MvcResult nativeResult = mvc.perform(nativeRequest).andReturn();

        MockHttpServletRequest legacyRequest = new MockHttpServletRequest(method, path);
        parameters.forEach(legacyRequest::addParameter);
        if (body != null) {
            legacyRequest.setContentType(MediaType.APPLICATION_JSON_VALUE);
            legacyRequest.setContent(body.getBytes(StandardCharsets.UTF_8));
        }
        HandlerExecutionChain chain = legacyMapping.getHandler(legacyRequest);
        assertThat(chain).as("legacy route for " + method + " " + path).isNotNull();
        MockHttpServletResponse legacyResponse = new MockHttpServletResponse();
        // The native request runs through the security filter (local admin);
        // the direct legacy invocation needs the same principal.
        legacyPrincipal.set(de.augmentia.oc.engine.http.security.Principal.localAdmin());
        try {
            legacyAdapter.handle(legacyRequest, legacyResponse, chain.getHandler());
        } finally {
            legacyPrincipal.set(de.augmentia.oc.engine.http.security.Principal.anonymous());
        }

        assertThat(nativeResult.getResponse().getStatus())
                .as("status of " + method + " " + path)
                .isEqualTo(legacyResponse.getStatus());
        assertThat(essence(nativeResult.getResponse().getContentType()))
                .as("content type of " + method + " " + path)
                .isEqualTo(essence(legacyResponse.getContentType()));
        JsonNode nativeBody = json.readTree(nativeResult.getResponse().getContentAsString());
        JsonNode legacyBody = json.readTree(legacyResponse.getContentAsString());
        assertThat(normalize(nativeBody))
                .as("body of " + method + " " + path)
                .isEqualTo(normalize(legacyBody));
    }

    private static String essence(String contentType) {
        if (contentType == null) return "";
        int semicolon = contentType.indexOf(';');
        return (semicolon < 0 ? contentType : contentType.substring(0, semicolon)).trim();
    }

    /** Drops volatile fields (timestamps, generated ids) before the comparison. */
    private JsonNode normalize(JsonNode node) {
        if (node.isObject()) {
            com.fasterxml.jackson.databind.node.ObjectNode copy = json.createObjectNode();
            java.util.Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                if (volatileField(entry.getKey(), entry.getValue())) continue;
                copy.set(entry.getKey(), normalize(entry.getValue()));
            }
            return copy;
        }
        if (node.isArray()) {
            com.fasterxml.jackson.databind.node.ArrayNode array = json.createArrayNode();
            for (JsonNode item : node) array.add(normalize(item));
            return array;
        }
        return node;
    }

    private static boolean volatileField(String name, JsonNode value) {
        if (name.equals("createdAt") || name.equals("updatedAt") || name.equals("time")) return true;
        return name.endsWith("At") || (name.equals("id") && value.isTextual()
                && value.asText().matches("[a-z]{2,4}_[0-9a-f]{16,}"));
    }
}
