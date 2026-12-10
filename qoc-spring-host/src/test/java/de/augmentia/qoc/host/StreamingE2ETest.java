package de.augmentia.qoc.host;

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
@org.springframework.boot.test.context.SpringBootTest(
        webEnvironment = org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
        "engine.storage=memory",
        "engine.recovery.enabled=false",
        "engine.workspace=${java.io.tmpdir}/qoc-streaming-e2e-test",
        "engine.llm-log.enabled=false",
        "engine.permission.default=allow-all"
        })
class StreamingE2ETest extends SpringHttpTestSupport {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-streaming-e2e-test");

    @org.junit.jupiter.api.BeforeAll
    static void setupWorkspace() throws IOException {
        Files.createDirectories(WORKSPACE);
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
