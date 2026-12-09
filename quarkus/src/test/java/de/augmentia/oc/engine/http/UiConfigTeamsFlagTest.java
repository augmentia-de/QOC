package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /config.js} exposes {@code teamsEnabled} so the UI can distinguish
 * "team module not installed" from "team module disabled" instead of hiding
 * the team options silently. The flag is only true when the implementation
 * is resolvable AND {@code qoc.team.enabled} is on.
 */
@QuarkusTest
@TestProfile(UiConfigTeamsFlagTest.Profile.class)
class UiConfigTeamsFlagTest {

    /** The profile turns the flag ON; without an implementation the exposed
     *  value must still be false (Instance is not resolvable). */
    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> overrides = new HashMap<>();
            overrides.put("qoc.team.enabled", "true");
            overrides.put("engine.storage", "memory");
            overrides.put("engine.recovery.enabled", "false");
            overrides.put("engine.workflow.recovery.enabled", "false");
            overrides.put("engine.provider.scripted", "true");
            overrides.put("engine.instructions.enabled", "false");
            return overrides;
        }
    }

    private static boolean implementationPresent() {
        try {
            Class.forName("de.augmentia.qoc.team.quarkus.TeamBeans");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Test
    void configJsExposesTeamsFlag() {
        String config = given()
                .get("/config.js")
                .then().statusCode(200)
                .extract().asString();
        boolean impl = implementationPresent();
        // Flag on + implementation present -> true; flag on without the team
        // profile -> false. Both cases are the contract the UI relies on.
        assertThat(config).contains(impl ? "\"teamsEnabled\":true" : "\"teamsEnabled\":false");
    }

    @Test
    void teamsRoutesAnswerNotFoundWithoutImplementation() {
        String config = given()
                .get("/config.js")
                .then().statusCode(200)
                .extract().asString();
        boolean teamsOn = config.contains("\"teamsEnabled\":true");
        // With teams on, the pack read must answer; without the module the
        // route is 404 team_not_found, never a silent 200 with content.
        given().get("/api/teams/packs/coding-team")
                .then().statusCode(teamsOn ? 200 : 404);
    }
}
