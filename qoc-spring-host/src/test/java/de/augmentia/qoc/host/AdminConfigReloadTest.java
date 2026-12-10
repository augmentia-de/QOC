package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

/**
 * Ported from the Quarkus host: {@code POST /api/config/reload} is guarded by
 * the admin role; the local no-auth mode uses the local admin.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.storage=memory",
        "engine.recovery.enabled=false",
        "engine.workflow.recovery.enabled=false",
        "engine.provider.scripted=true",
        "engine.instructions.enabled=false"
})
class AdminConfigReloadTest extends SpringHttpTestSupport {

    @Test
    void localAdminMayReloadConfig() {
        given()
                .contentType("application/json")
                .body("{}")
                .post("/api/config/reload")
                .then().statusCode(200)
                .body("status", equalTo("reloaded"));
    }
}
