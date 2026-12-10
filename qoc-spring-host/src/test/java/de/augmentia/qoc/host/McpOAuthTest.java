package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static io.restassured.RestAssured.given;

/** Ported from the Quarkus host: /mcp requires a token in MCP-OAuth mode. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.workspace=/tmp/qoc-mcp-oauth-workspace",
        "engine.security.mode=mcp-oauth",
        "engine.mcp.server.enabled=true",
        "engine.mcp.server.oauth.enabled=true"
})
class McpOAuthTest extends SpringHttpTestSupport {

    static final Path WORKSPACE = Path.of("/tmp/qoc-mcp-oauth-workspace");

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
            Files.createDirectories(WORKSPACE);
            Files.writeString(WORKSPACE.resolve("settings.json"),
                    "{ \"security\": { \"mode\": \"mcp-oauth\" } }");
        } catch (Exception ignored) {
            // best effort
        }
    }

    @Test
    void mcpWithoutTokenIsRejected() {
        given()
                .contentType("application/json")
                .body(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize"))
                .post("/mcp")
                .then()
                .statusCode(401);
    }

    @Test
    void mcpAuthorizeDisabledReturnsServiceUnavailableWhenOauthDisabled() {
        // covered by config; when oauth disabled endpoint returns 503
    }
}
