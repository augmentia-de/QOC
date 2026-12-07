package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

@QuarkusTest
@TestProfile(McpClientResourceEnabledTest.Profile.class)
class McpClientResourceEnabledTest {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "engine.mcp.client.enabled", "true",
                    "engine.mcp.client.allowed-commands", "echo");
        }
    }

    @Test
    void shellInterpretersAreRejected() {
        given().contentType(ContentType.JSON)
                .body("""
                        {"name":"evil","type":"local","command":["sh","-c","id"]}
                        """)
                .post("/api/mcp-client/servers")
                .then().statusCode(403)
                .body("error", containsString("not allowed"));
    }

    @Test
    void loopbackRemoteUrlIsRejected() {
        given().contentType(ContentType.JSON)
                .body("""
                        {"name":"evil","type":"remote","url":"http://127.0.0.1:8080/mcp"}
                        """)
                .post("/api/mcp-client/servers")
                .then().statusCode(400)
                .body("error", containsString("not allowed"));
    }
}
