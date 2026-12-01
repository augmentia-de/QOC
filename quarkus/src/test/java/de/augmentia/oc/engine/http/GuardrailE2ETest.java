package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2E tests for guardrail enforcement on agent input/output.
 */
@QuarkusTest
@TestProfile(GuardrailE2ETest.Profile.class)
class GuardrailE2ETest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-guardrail-e2e-test");

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            try {
                Files.createDirectories(WORKSPACE);
            } catch (IOException ignored) {
            }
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
    void agentWithGuardrailsCanBeCreated() {
        Map<String, Object> agent = new HashMap<>();
        agent.put("id", "guardrail-test-agent");
        agent.put("name", "Guardrail Test Agent");
        agent.put("version", "1.0.0");
        agent.put("category", "test");
        agent.put("model", "deepseek-v4.1-flash");
        agent.put("temperature", 0.3);
        agent.put("maxTokens", 256);
        agent.put("topP", 1.0);
        agent.put("tools", List.of());
        agent.put("guardrailsInput", List.of("pii-redaction"));
        agent.put("guardrailsOutput", List.of("secret-scan"));
        agent.put("hooks", List.of());
        agent.put("jsonOutput", false);
        agent.put("active", true);
        agent.put("systemPrompt", "Reply briefly.");

        given().contentType("application/json").body(agent)
                .post("/api/agents").then().statusCode(201);

        // Verify guardrails persisted
        given().get("/api/agents/guardrail-test-agent")
                .then().statusCode(200)
                .body("guardrailsInput", org.hamcrest.Matchers.hasItem("pii-redaction"))
                .body("guardrailsOutput", org.hamcrest.Matchers.hasItem("secret-scan"));

        // Cleanup
        given().delete("/api/agents/guardrail-test-agent");
    }
}
