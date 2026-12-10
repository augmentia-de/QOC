package de.augmentia.qoc.host;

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
@org.springframework.boot.test.context.SpringBootTest(
        webEnvironment = org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
        "engine.storage=memory",
        "engine.recovery.enabled=false",
        "engine.workspace=${java.io.tmpdir}/qoc-guardrail-e2e-test",
        "engine.llm-log.enabled=false",
        "engine.permission.default=allow-all"
        })
class GuardrailE2ETest extends SpringHttpTestSupport {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-guardrail-e2e-test");

    @org.junit.jupiter.api.BeforeAll
    static void setupWorkspace() throws IOException {
        Files.createDirectories(WORKSPACE);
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
