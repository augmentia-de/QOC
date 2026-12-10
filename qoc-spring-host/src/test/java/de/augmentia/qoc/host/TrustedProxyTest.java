package de.augmentia.qoc.host;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;

/** Ported from the Quarkus host: a trusted proxy identity header is accepted. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.workspace=/tmp/qoc-trusted-proxy-workspace",
        "engine.security.mode=proxy",
        "engine.security.trusted-proxies=127.0.0.1/32"
})
class TrustedProxyTest extends SpringHttpTestSupport {

    static final Path WORKSPACE = Path.of("/tmp/qoc-trusted-proxy-workspace");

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
            Files.writeString(WORKSPACE.resolve("settings.json"),
                    "{ \"security\": { \"mode\": \"proxy\", \"trustedProxies\": [\"127.0.0.1/32\"] } }");
        } catch (Exception ignored) {
            // best effort
        }
    }

    @BeforeAll
    static void ensureWorkspace() throws Exception {
        if (!Files.exists(WORKSPACE.resolve("alice"))) {
            Files.createDirectories(WORKSPACE.resolve("alice"));
        }
    }

    @Test
    void trustedProxyHeaderIsAccepted() {
        given()
                .contentType("application/json")
                .header("X-Forwarded-For", "127.0.0.1")
                .header("X-Forwarded-User", "alice")
                .body("{}")
                .post("/api/session")
                .then()
                .statusCode(200)
                .body("data.directory", endsWith("alice"));
    }
}
