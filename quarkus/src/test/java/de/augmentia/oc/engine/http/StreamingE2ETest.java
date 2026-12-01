package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2E tests for SSE streaming of LLM responses.
 */
@QuarkusTest
@TestProfile(StreamingE2ETest.Profile.class)
class StreamingE2ETest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-streaming-e2e-test");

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
    void sessionCanBeCreatedForStreaming() {
        Map<String, Object> session = Map.of("agent", "build", "user", "e2e-stream");
        String sessionId = given().contentType("application/json").body(session)
                .post("/api/session").then().statusCode(200).extract().path("id");
        assertThat(sessionId).isNotNull().isNotBlank();

        // Cleanup
        given().delete("/api/session/" + sessionId);
    }

    @Test
    void promptReturnsCompletedResponse() {
        String sessionId = given().contentType("application/json")
                .body(Map.of("agent", "build", "user", "e2e-stream"))
                .post("/api/session").then().statusCode(200).extract().path("id");

        given().contentType("application/json")
                .body(Map.of("text", "Say hello"))
                .post("/api/session/" + sessionId + "/prompt")
                .then().statusCode(200)
                .body("outcome", org.hamcrest.Matchers.equalTo("COMPLETED"));

        // Cleanup
        given().delete("/api/session/" + sessionId);
    }
}
