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
 * {@code engine.default-agent}: sessions (and one-shot runs) created without
 * an explicit agent must use the configured process default instead of the
 * hard-coded legacy {@code build} fallback. The UI reads the same value via
 * {@code /config.js} (key {@code defaultAgent}) to preselect its agent
 * dropdown.
 */
@QuarkusTest
@TestProfile(EngineDefaultAgentTest.Profile.class)
class EngineDefaultAgentTest {

    /** A built-in agent that is NOT the legacy "build" default. */
    static final String CONFIGURED_DEFAULT = "plan";

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> overrides = new HashMap<>();
            overrides.put("engine.default-agent", CONFIGURED_DEFAULT);
            overrides.put("engine.provider.scripted", "true");
            overrides.put("engine.instructions.enabled", "false");
            return overrides;
        }
    }

    @Test
    void sessionWithoutAgentUsesConfiguredDefault() {
        // The DTO carries the agent ID (agt_...), not the name, so prove the
        // default via a control session with the explicit configured agent.
        String defaultAgent = agentOf(given()
                .contentType("application/json")
                .body("{}")
                .post("/api/session"));
        String planAgent = agentOf(given()
                .contentType("application/json")
                .body(Map.of("agent", CONFIGURED_DEFAULT))
                .post("/api/session"));
        String buildAgent = agentOf(given()
                .contentType("application/json")
                .body(Map.of("agent", "build"))
                .post("/api/session"));
        assertThat(defaultAgent).isEqualTo(planAgent);
        assertThat(defaultAgent).isNotEqualTo(buildAgent);
    }

    @Test
    void explicitAgentStillWins() {
        String explicitBuild = agentOf(given()
                .contentType("application/json")
                .body(Map.of("agent", "build"))
                .post("/api/session"));
        String noAgent = agentOf(given()
                .contentType("application/json")
                .body("{}")
                .post("/api/session"));
        String explicitPlan = agentOf(given()
                .contentType("application/json")
                .body(Map.of("agent", CONFIGURED_DEFAULT))
                .post("/api/session"));
        // The explicit agent is applied as-is; the configured default only
        // fills the blank case.
        assertThat(explicitBuild).isNotEqualTo(noAgent);
        assertThat(explicitPlan).isEqualTo(noAgent);
    }

    private static String agentOf(io.restassured.response.Response response) {
        return response.then().statusCode(200).extract().path("data.agent");
    }

    @Test
    void configJsExposesDefaultAgentForTheUi() {
        String config = given()
                .get("/config.js")
                .then().statusCode(200)
                .extract().asString();
        assertThat(config).contains("\"defaultAgent\":\"" + CONFIGURED_DEFAULT + "\"");
    }
}
