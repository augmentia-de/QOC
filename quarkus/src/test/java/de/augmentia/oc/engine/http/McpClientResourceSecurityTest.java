package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;

@QuarkusTest
class McpClientResourceSecurityTest {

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
