package de.augmentia.qoc.host;

import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Ported from the Quarkus host: in the registry role the catalogue/authoring
 * API stays available while execution and MCP tool calls are rejected.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "engine.role=registry")
class RegistryModeTest extends SpringHttpTestSupport {

    @Test
    void healthExposesRegistryRole() {
        given().get("/api/health")
                .then().statusCode(200)
                .body("role", equalTo("registry"))
                .body("mode", equalTo("server"));
    }

    @Test
    void executionEndpointsAreRejected() {
        given()
                .contentType(ContentType.JSON)
                .body(Map.of("prompt", "hello"))
                .post("/api/run")
                .then().statusCode(503)
                .body("_tag", equalTo("RegistryMode"));

        given()
                .contentType(ContentType.JSON)
                .post("/api/session")
                .then().statusCode(503)
                .body("_tag", equalTo("RegistryMode"));
    }

    @Test
    void agentCatalogueStaysAvailable() {
        given().get("/api/agent")
                .then().statusCode(200)
                .body("data", notNullValue());

        given().get("/api/agent/plan")
                .then().statusCode(200)
                .body("name", equalTo("plan"))
                .body("config", notNullValue());
    }

    @Test
    void mcpToolCallsAreRejected() {
        given()
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "jsonrpc", "2.0",
                        "id", 1,
                        "method", "tools/call",
                        "params", Map.of("name", "qoc_run_agent")))
                .post("/mcp")
                .then().statusCode(503);
    }
}
