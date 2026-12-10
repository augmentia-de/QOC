package de.augmentia.qoc.host;


import de.augmentia.oc.engine.http.Engine;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end compaction check with a deterministic provider.
 *
 * <p>It measures the estimated context tokens through the same
 * {@code ContextBuilder} path the model uses, then triggers the public compact
 * endpoint and measures again.</p>
 */
@org.springframework.boot.test.context.SpringBootTest(
        webEnvironment = org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
        "engine.provider.scripted=true",
        "engine.workspace=/tmp/qoc-compaction-e2e",
        "engine.instructions.enabled=true",
        "engine.revert.snapshot.enabled=false",
        "engine.llm-log.enabled=false"
        })
class CompactionE2ETest extends SpringHttpTestSupport {

    private static final Path WORKSPACE = Path.of("/tmp/qoc-compaction-e2e");
    private static final int MESSAGE_COUNT = 12;

    @org.springframework.beans.factory.annotation.Autowired
    Engine engine;


    @BeforeAll
    static void setupWorkspace() throws Exception {
        Files.createDirectories(WORKSPACE.resolve("src"));
        Files.writeString(WORKSPACE.resolve("AGENTS.md"), "# Compaction E2E\n");
    }

    @Test
    void compactionReducesThePreparedContext() {
        String sessionId = createSession();
        String payload = "Compaction context probe. ".repeat(80);

        for (int i = 0; i < MESSAGE_COUNT; i++) {
            given()
                    .contentType("application/json")
                    .body(Map.of("text", payload + " turn " + i))
                    .post("/api/session/" + sessionId + "/prompt")
                    .then().statusCode(200);
        }

        int before = engine.contextTokens(de.augmentia.oc.engine.core.model.SessionId.parse(sessionId));
        var compact = given()
                .post("/api/session/" + sessionId + "/compact")
                .then().statusCode(200)
                .extract().response();
        int after = engine.contextTokens(de.augmentia.oc.engine.core.model.SessionId.parse(sessionId));

        System.out.println("compaction context size: before=" + before + " tokens, after=" + after + " tokens");
        assertThat(compact.jsonPath().getBoolean("compacted")).isTrue();
        assertThat(before).isGreaterThan(0);
        assertThat(after).isGreaterThan(0);
        assertThat(after).isLessThan(before);

        given()
                .contentType("application/json")
                .body(Map.of("text", "After compaction, answer briefly."))
                .post("/api/session/" + sessionId + "/prompt")
                .then().statusCode(200);
    }

    private static String createSession() {
        return given()
                .contentType("application/json")
                .body(Map.of())
                .post("/api/session")
                .then().statusCode(200)
                .extract().path("id");
    }
}
