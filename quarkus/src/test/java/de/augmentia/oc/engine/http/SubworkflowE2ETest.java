package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
@TestProfile(SubworkflowE2ETest.Profile.class)
class SubworkflowE2ETest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-subworkflow-e2e-test");

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            try { Files.createDirectories(WORKSPACE); } catch (IOException ignored) { }
            Map<String, String> overrides = new HashMap<>();
            overrides.put("engine.storage", "memory");
            overrides.put("engine.recovery.enabled", "false");
            overrides.put("engine.workspace", WORKSPACE.toString());
            overrides.put("engine.llm-log.enabled", "false");
            overrides.put("engine.permission.default", "allow-all");
            return overrides;
        }
    }

    @Test
    void subworkflowEndpointExists() {
        given().get("/api/workflows").then().statusCode(200);
    }

    @Test
    void createAndRetrieveSubworkflow() {
        Map<String, Object> node1 = new LinkedHashMap<>();
        node1.put("id", "a1");
        node1.put("type", "agent");
        node1.put("position", Map.of("x", 0, "y", 0));
        Map<String, Object> node1Data = new LinkedHashMap<>();
        node1Data.put("title", "Sub Agent");
        node1Data.put("agentRef", "build");
        node1.put("data", node1Data);

        Map<String, Object> node2 = new LinkedHashMap<>();
        node2.put("id", "end");
        node2.put("type", "end");
        node2.put("position", Map.of("x", 300, "y", 0));
        node2.put("data", Map.of("title", "Done"));

        Map<String, Object> edge1 = new LinkedHashMap<>();
        edge1.put("id", "e1");
        edge1.put("source", "a1");
        edge1.put("target", "end");
        edge1.put("type", "default");

        Map<String, Object> agent1 = new LinkedHashMap<>();
        agent1.put("id", "build");
        agent1.put("name", "Build");
        agent1.put("version", "1.0.0");
        agent1.put("model", "deepseek-v4.1-flash");
        agent1.put("temperature", 0.3);
        agent1.put("maxTokens", 256);
        agent1.put("topP", 1.0);
        agent1.put("tools", List.of());
        agent1.put("guardrailsInput", List.of());
        agent1.put("guardrailsOutput", List.of());
        agent1.put("hooks", List.of());
        agent1.put("jsonOutput", false);
        agent1.put("active", true);
        agent1.put("systemPrompt", "Reply briefly.");

        Map<String, Object> subWf = new LinkedHashMap<>();
        subWf.put("name", "E2E Subworkflow Test");
        subWf.put("version", "1.0.0");
        subWf.put("status", "draft");
        subWf.put("nodes", List.of(node1, node2));
        subWf.put("edges", List.of(edge1));
        subWf.put("agents", List.of(agent1));

        String subId = given().contentType("application/json").body(Map.of("name", "E2E Subworkflow Test"))
                .post("/api/workflows").then().statusCode(201).extract().path("id");

        subWf.put("id", subId);

        given().contentType("application/json").body(subWf)
                .put("/api/workflows/" + subId).then().statusCode(200);

        given().get("/api/workflows/" + subId)
                .then().statusCode(200)
                .body("name", org.hamcrest.Matchers.equalTo("E2E Subworkflow Test"));

        given().delete("/api/workflows/" + subId);
    }
}
