package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;

/** Trust is anchored to the TCP peer, not to a client-supplied header. */
@QuarkusTest
@TestProfile(TrustedProxySpoofTest.Profile.class)
class TrustedProxySpoofTest {

    static final Path WORKSPACE = Path.of("/tmp/qoc-trusted-proxy-spoof-workspace-2");

    public static class Profile implements QuarkusTestProfile {
        static {
            try {
                if (Files.exists(WORKSPACE)) {
                    Files.walk(WORKSPACE).sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (Exception ignored) {}
                    });
                }
                Files.createDirectories(WORKSPACE.resolve("alice"));
                Files.writeString(WORKSPACE.resolve("settings.json"),
                        "{ \"security\": { \"mode\": \"proxy\", \"trustedProxies\": [\"10.0.0.0/8\"] } }");
            } catch (Exception ignored) {
            }
        }

        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> overrides = new HashMap<>();
            overrides.put("engine.workspace", WORKSPACE.toString());
            overrides.put("engine.security.mode", "proxy");
            overrides.put("engine.security.trusted-proxies", "10.0.0.0/8");
            return overrides;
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
