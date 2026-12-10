package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ported from the Quarkus host: sessions created without an explicit agent use
 * {@code engine.default-agent}, and the UI sees the same value in
 * {@code /config.js}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.default-agent=plan",
        "engine.provider.scripted=true",
        "engine.instructions.enabled=false"
})
class EngineDefaultAgentTest extends SpringHttpTestSupport {

    static final String CONFIGURED_DEFAULT = "plan";

    @Test
    void sessionWithoutAgentUsesConfiguredDefault() {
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
