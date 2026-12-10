package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;

import static io.restassured.RestAssured.given;

/** Ported from the Quarkus host: trust is anchored to the TCP peer. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.workspace=/tmp/qoc-trusted-proxy-spoof-workspace-2",
        "engine.security.mode=proxy",
        "engine.security.trusted-proxies=10.0.0.0/8"
})
class TrustedProxySpoofTest extends SpringHttpTestSupport {

    static final Path WORKSPACE = Path.of("/tmp/qoc-trusted-proxy-spoof-workspace-2");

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
                    "{ \"security\": { \"mode\": \"proxy\", \"trustedProxies\": [\"10.0.0.0/8\"] } }");
        } catch (Exception ignored) {
            // best effort
        }
    }

    @Test
    void clientCannotSpoofTrustedProxyWithForwardedFor() {
        given()
                .contentType("application/json")
                .header("X-Forwarded-For", "10.0.0.1")
                .header("X-Forwarded-User", "alice")
                .body("{}")
                .post("/api/session")
                .then()
                .statusCode(401);
    }
}
