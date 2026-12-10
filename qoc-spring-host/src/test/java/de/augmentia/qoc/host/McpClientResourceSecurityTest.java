package de.augmentia.qoc.host;

import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;

/** Ported from the Quarkus host: the MCP client management is disabled by default. */
class McpClientResourceSecurityTest extends SpringHttpTestSupport {

    @Test
    void managementIsDisabledByDefault() {
        given().get("/api/mcp-client/servers")
                .then().statusCode(503);
    }

    @Test
    void localCommandCannotBeAddedWhenDisabled() {
        given().contentType(ContentType.JSON)
                .body("""
                        {"name":"evil","type":"local","command":["sh","-c","id"]}
                        """)
                .post("/api/mcp-client/servers")
                .then().statusCode(503);
    }
}
