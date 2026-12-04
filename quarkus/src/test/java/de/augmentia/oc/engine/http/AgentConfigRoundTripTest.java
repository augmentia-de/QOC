package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/** HTTP-level round trips for agent identity, inline config and workflow save. */
@QuarkusTest
@TestProfile(AgentConfigRoundTripTest.Profile.class)
class AgentConfigRoundTripTest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-agent-config-roundtrip-test");

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            try {
                Files.createDirectories(WORKSPACE);
            } catch (IOException ignored) {
                // Best effort; the engine can create the workspace.
            }
            Map<String, String> overrides = new HashMap<>();
            overrides.put("engine.storage", "memory");
            overrides.put("engine.recovery.enabled", "false");
            overrides.put("engine.workspace", WORKSPACE.toString());
            overrides.put("engine.llm-log.enabled", "false");
            overrides.put("engine.workflow.storage", "memory");
            overrides.put("engine.workflow.recovery.enabled", "false");
            overrides.put("quarkus.datasource.jdbc.url", "");
            overrides.put("quarkus.datasource.devservices.enabled", "false");
            overrides.put("quarkus.flyway.enabled", "false");
            return overrides;
        }
    }

    @Test
    void agentSaveKeepsConfigAndDoesNotCreateASecondVersionOnRename() {
        String id = "rt-agent-" + System.nanoTime();
        String renamed = "Renamed Roundtrip Agent";
        Path generatedMarkdown = AgentMarkdownLoader.globalAgentDir().resolve(id + ".md");

        try {
            given().contentType(ContentType.JSON)
                    .body(agent(id, "Roundtrip Agent"))
                    .post("/api/agents")
                    .then().statusCode(201);

            Map<String, Object> saved = agent(id, renamed);
            given().contentType(ContentType.JSON)
                    .body(saved)
                    .put("/api/agents/" + id)
                    .then().statusCode(200);

            var response = given().get("/api/agents/" + id)
                    .then().statusCode(200)
                    .extract().response();
            assertThat(response.jsonPath().getString("id")).isEqualTo(id);
            assertThat(response.jsonPath().getString("name")).isEqualTo(renamed);
            assertThat(response.jsonPath().getString("category")).isEqualTo("example");
            assertThat(response.jsonPath().getInt("maxTurns")).isEqualTo(7);
            assertThat(response.jsonPath().getDouble("maxCost")).isEqualTo(0.5);
            assertThat(response.jsonPath().getBoolean("jsonOutput")).isTrue();
            assertThat(response.jsonPath().getMap("responseSchema"))
                    .containsEntry("type", "object");
            assertThat(response.jsonPath().getList("hooks")).containsExactly("audit-log");
            assertThat(response.jsonPath().getList("skills.fixed")).containsExactly("code-review");
            assertThat(response.jsonPath().getString("skills.mode")).isEqualTo("FIXED");
            assertThat(response.jsonPath().getString("dataPolicyRules")).isEqualTo("no-customer-data");

            List<Map<String, Object>> all = given().get("/api/agents")
                    .then().statusCode(200)
                    .extract().jsonPath().getList("agents");
            assertThat(all).filteredOn(a -> id.equals(a.get("id"))).hasSize(1);
            assertThat(all).filteredOn(a -> renamed.equals(a.get("name"))).hasSize(1);
            assertThat(all).filteredOn(a -> "roundtrip-agent".equals(a.get("id"))).isEmpty();
        } finally {
            given().delete("/api/agents/" + id).then().statusCode(200);
            try {
                Files.deleteIfExists(generatedMarkdown);
            } catch (IOException ignored) {
                // Generated Markdown is best effort; nothing to assert here.
            }
        }
    }

    @Test
    void workflowSaveKeepsInlineAgentConfig() {
        String id = "rt-wf-" + System.nanoTime();

        given().contentType(ContentType.JSON)
                .body(workflow(id))
                .put("/api/workflows/" + id)
                .then().statusCode(200);

        var response = given().get("/api/workflows/" + id)
                .then().statusCode(200)
                .extract().response();
        List<Map<String, Object>> nodes = response.jsonPath().getList("nodes");
        Map<String, Object> data = nodes.stream()
                .filter(n -> "agent".equals(n.get("type")))
                .map(n -> (Map<String, Object>) n.get("data"))
                .findFirst()
                .orElseThrow();

        assertThat(data).isNotNull();
        assertThat(data).containsEntry("agentCategory", "example");
        assertThat(data).containsEntry("agentName", "Roundtrip Agent");
        assertThat(data).containsEntry("agentVersion", "1.2.3");
        assertThat(data).containsEntry("maxTurns", 7);
        assertThat(data).containsEntry("jsonOutput", true);
        assertThat(data).containsEntry("maxTokens", 9000);
        assertThat(data).containsEntry("dataPolicyRules", "no-customer-data");
        assertThat(data.get("responseSchema")).isNotNull();
        assertThat(String.valueOf(data.get("responseSchema"))).contains("properties");
    }

    private static Map<String, Object> agent(String id, String name) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("required", List.of("verdict"));
        schema.put("properties", Map.of("verdict", Map.of("type", "string")));

        Map<String, Object> agent = new LinkedHashMap<>();
        agent.put("id", id);
        agent.put("name", name);
        agent.put("version", "1.2.3");
        agent.put("category", "example");
        agent.put("model", "gpt-4o-mini");
        agent.put("temperature", 0.27);
        agent.put("maxTokens", 9000);
        agent.put("topP", 0.85);
        agent.put("tools", List.of("read", "grep"));
        agent.put("guardrailsInput", List.of("pii-redaction"));
        agent.put("guardrailsOutput", List.of("secret-scan"));
        agent.put("hooks", List.of("audit-log"));
        agent.put("jsonOutput", true);
        agent.put("active", true);
        agent.put("systemPrompt", "Return a structured verdict.");
        agent.put("responseSchema", schema);
        agent.put("ownerId", "");
        agent.put("rolesAllowed", List.of("*"));
        agent.put("mode", "all");
        agent.put("skills", List.of("code-review"));
        agent.put("maxTurns", 7);
        agent.put("maxCost", 0.5);
        agent.put("requiresHITL", false);
        agent.put("permissions", List.of());
        agent.put("dataPolicyRules", "no-customer-data");
        return agent;
    }

    private static Map<String, Object> workflow(String id) {
        Map<String, Object> nodeData = new LinkedHashMap<>();
        nodeData.put("title", "Roundtrip Agent");
        nodeData.put("agentName", "Roundtrip Agent");
        nodeData.put("agentCategory", "example");
        nodeData.put("agentVersion", "1.2.3");
        nodeData.put("agentRef", "");
        nodeData.put("jsonOutput", true);
        nodeData.put("responseSchema", Map.of(
                "type", "object",
                "required", List.of("verdict"),
                "properties", Map.of("verdict", Map.of("type", "string"))));
        nodeData.put("maxTurns", 7);
        nodeData.put("maxCost", 0.5);
        nodeData.put("maxTokens", 9000);
        nodeData.put("model", "gpt-4o-mini");
        nodeData.put("dataPolicyRules", "no-customer-data");
        nodeData.put("tools", List.of("read", "grep"));
        nodeData.put("hooks", List.of("audit-log"));
        nodeData.put("skills", List.of("code-review"));
        nodeData.put("customized", true);

        Map<String, Object> workflow = new LinkedHashMap<>();
        workflow.put("id", id);
        workflow.put("name", id);
        workflow.put("version", "1.0.0");
        workflow.put("status", "draft");
        workflow.put("nodes", List.of(
                Map.of("id", "start", "type", "start"),
                Map.of("id", "agent", "type", "agent", "data", nodeData),
                Map.of("id", "end", "type", "end")));
        workflow.put("edges", List.of(
                Map.of("id", "e1", "source", "start", "target", "agent"),
                Map.of("id", "e2", "source", "agent", "target", "end")));
        workflow.put("agents", List.of());
        return workflow;
    }
}
