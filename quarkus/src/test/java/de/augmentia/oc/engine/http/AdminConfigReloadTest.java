package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

/**
 * {@code POST /api/config/reload} is guarded by the admin role, not by a
 * hard-coded principal name. Local no-auth mode uses the {@code local} admin,
 * so the endpoint must work there.
 */
@QuarkusTest
@TestProfile(AdminConfigReloadTest.Profile.class)
class AdminConfigReloadTest {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "engine.storage", "memory",
                    "engine.recovery.enabled", "false",
                    "engine.workflow.recovery.enabled", "false",
                    "engine.provider.scripted", "true",
                    "engine.instructions.enabled", "false");
        }
    }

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
