package de.augmentia.qoc.host;

import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

/** Ported from the Quarkus host: MCP client management enabled with an allowlist. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.mcp.client.enabled=true",
        "engine.mcp.client.allowed-commands=echo"
})
class McpClientResourceEnabledTest extends SpringHttpTestSupport {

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
