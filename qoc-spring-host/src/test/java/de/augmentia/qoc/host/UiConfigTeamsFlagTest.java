package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ported from the Quarkus host: {@code /config.js} exposes
 * {@code teamsEnabled} only when the implementation is resolvable and the flag
 * is on.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "qoc.team.enabled=true",
        "engine.storage=memory",
        "engine.recovery.enabled=false",
        "engine.workflow.recovery.enabled=false",
        "engine.provider.scripted=true",
        "engine.instructions.enabled=false"
})
class UiConfigTeamsFlagTest extends SpringHttpTestSupport {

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
        assertThat(config).contains(impl ? "\"teamsEnabled\":true" : "\"teamsEnabled\":false");
    }

    @Test
    void teamsRoutesAnswerNotFoundWithoutImplementation() {
        String config = given()
                .get("/config.js")
                .then().statusCode(200)
                .extract().asString();
        boolean teamsOn = config.contains("\"teamsEnabled\":true");
        given().get("/api/teams/packs/coding-team")
                .then().statusCode(teamsOn ? 200 : 404);
    }
}
