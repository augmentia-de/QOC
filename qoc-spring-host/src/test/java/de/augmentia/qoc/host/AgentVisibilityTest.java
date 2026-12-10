package de.augmentia.qoc.host;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;

/**
 * Ported from the Quarkus host: agent visibility and authoring rights in PROXY
 * auth mode, driven by the trusted-proxy identity headers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.workspace=/tmp/opencode/qoc-agent-visibility-workspace",
        "engine.settings.global=/tmp/opencode/qoc-agent-visibility-workspace/global-settings.json",
        "engine.security.mode=proxy",
        "engine.security.trusted-proxies=127.0.0.1/32"
})
class AgentVisibilityTest extends SpringHttpTestSupport {

    static final Path WORKSPACE = Path.of("/tmp/opencode/qoc-agent-visibility-workspace");

    static {
        try {
            if (Files.exists(WORKSPACE)) {
                Files.walk(WORKSPACE).sorted((a, b) -> b.compareTo(a)).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                        // best effort
                    }
                });
            }
            Files.createDirectories(WORKSPACE.resolve("alice"));
            Files.writeString(WORKSPACE.resolve("global-settings.json"), """
                    {
                      "agents": [
                        { "name": "research", "roles": ["qoc-user"] },
                        { "name": "secret" }
                      ]
                    }
                    """);
        } catch (Exception ignored) {
            // best effort
        }
    }

    @BeforeAll
    static void ensureWorkspace() throws Exception {
        Files.createDirectories(WORKSPACE.resolve("alice"));
    }

    @Test
    void nonAdminSeesOnlyAllowedAgents() {
        given()
                .header("X-Forwarded-For", "127.0.0.1")
                .header("X-Forwarded-User", "alice")
                .header("X-Forwarded-Roles", "qoc-user")
                .get("/api/agent")
                .then()
                .statusCode(200)
                .body("canAuthor", org.hamcrest.Matchers.is(false))
                .body("data.name", hasItems("build", "plan", "research"))
                .body("data.name", not(hasItem("secret")));
    }

    @Test
    void adminSeesAllAgents() {
        given()
                .header("X-Forwarded-For", "127.0.0.1")
                .header("X-Forwarded-User", "bob")
                .header("X-Forwarded-Roles", "qoc-admin")
                .get("/api/agent")
                .then()
                .statusCode(200)
                .body("canAuthor", org.hamcrest.Matchers.is(true))
                .body("data.name", hasItem("secret"));
    }

    @Test
    void nonAdminCannotFetchAdminOnlyAgent() {
        given()
                .header("X-Forwarded-For", "127.0.0.1")
                .header("X-Forwarded-User", "alice")
                .header("X-Forwarded-Roles", "qoc-user")
                .get("/api/agent/secret")
                .then()
                .statusCode(403);
    }

    @Test
    void nonAdminCannotCreateSessionWithAdminOnlyAgent() {
        given()
                .contentType("application/json")
                .header("X-Forwarded-For", "127.0.0.1")
                .header("X-Forwarded-User", "alice")
                .header("X-Forwarded-Roles", "qoc-user")
                .body("{\"agent\":\"secret\"}")
                .post("/api/session")
                .then()
                .statusCode(403);
    }

    @Test
    void explicitRoleAllowsSessionCreation() {
        given()
                .contentType("application/json")
                .header("X-Forwarded-For", "127.0.0.1")
                .header("X-Forwarded-User", "alice")
                .header("X-Forwarded-Roles", "qoc-user")
                .body("{\"agent\":\"research\"}")
                .post("/api/session")
                .then()
                .statusCode(200);
    }
}
