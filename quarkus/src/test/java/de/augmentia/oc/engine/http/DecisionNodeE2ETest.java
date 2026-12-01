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
@TestProfile(DecisionNodeE2ETest.Profile.class)
class DecisionNodeE2ETest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-decision-e2e-test");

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
    void decisionNodeWorkflowCanBeCreated() {
        Map<String, Object> nodeStart = new LinkedHashMap<>();
        nodeStart.put("id", "start");
        nodeStart.put("type", "agent");
        nodeStart.put("position", Map.of("x", 0, "y", 0));
        Map<String, Object> startData = new LinkedHashMap<>();
        startData.put("title", "Start");
        startData.put("agentRef", "build");
        nodeStart.put("data", startData);

        Map<String, Object> branch1 = new LinkedHashMap<>();
        branch1.put("condition", "score >= 80");
        branch1.put("target", "high");

        Map<String, Object> branch2 = new LinkedHashMap<>();
        branch2.put("condition", "score >= 50");
        branch2.put("target", "medium");

        List<Map<String, Object>> branches = new ArrayList<>();
        branches.add(branch1);
        branches.add(branch2);

        Map<String, Object> nodeDec = new LinkedHashMap<>();
        nodeDec.put("id", "dec");
        nodeDec.put("type", "decision");
        nodeDec.put("position", Map.of("x", 150, "y", 0));
        Map<String, Object> decData = new LinkedHashMap<>();
        decData.put("title", "Score Check");
        decData.put("condition", "score >= 80");
        decData.put("branches", branches);
        decData.put("defaultTarget", "low");
        nodeDec.put("data", decData);

        Map<String, Object> nodeHigh = new LinkedHashMap<>();
        nodeHigh.put("id", "high");
        nodeHigh.put("type", "agent");
        nodeHigh.put("position", Map.of("x", 300, "y", 0));
        nodeHigh.put("data", Map.of("title", "High", "agentRef", "build"));

        Map<String, Object> nodeMedium = new LinkedHashMap<>();
        nodeMedium.put("id", "medium");
        nodeMedium.put("type", "agent");
        nodeMedium.put("position", Map.of("x", 300, "y", 100));
        nodeMedium.put("data", Map.of("title", "Medium", "agentRef", "build"));

        Map<String, Object> nodeLow = new LinkedHashMap<>();
        nodeLow.put("id", "low");
        nodeLow.put("type", "agent");
        nodeLow.put("position", Map.of("x", 300, "y", 200));
        nodeLow.put("data", Map.of("title", "Low", "agentRef", "build"));

        Map<String, Object> nodeEnd = new LinkedHashMap<>();
        nodeEnd.put("id", "end");
        nodeEnd.put("type", "end");
        nodeEnd.put("position", Map.of("x", 450, "y", 0));
        nodeEnd.put("data", Map.of("title", "Done"));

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

        Map<String, Object> wf = new LinkedHashMap<>();
        wf.put("name", "E2E Decision Workflow");
        wf.put("version", "1.0.0");
        wf.put("status", "draft");
        wf.put("nodes", List.of(nodeStart, nodeDec, nodeHigh, nodeMedium, nodeLow, nodeEnd));
        wf.put("edges", List.of(Map.of("id", "e1", "source", "start", "target", "dec", "type", "default")));
        wf.put("agents", List.of(agent1));

        String id = given().contentType("application/json").body(Map.of("name", "E2E Decision Workflow"))
                .post("/api/workflows").then().statusCode(201).extract().path("id");

        // Update the id in the workflow
        wf.put("id", id);

        // Save full workflow with decision node
        given().contentType("application/json").body(wf)
                .put("/api/workflows/" + id).then().statusCode(200);

        given().get("/api/workflows/" + id)
                .then().statusCode(200)
                .body("nodes.size()", org.hamcrest.Matchers.greaterThanOrEqualTo(4));

        given().delete("/api/workflows/" + id);
    }
}
