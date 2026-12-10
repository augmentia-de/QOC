package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Chat-facing team API: lists teams without a project, labels team sessions,
 * and keeps ordinary sessions free of a team binding.
 */
@QuarkusTest
@TestProfile(TeamChatApiTest.Profile.class)
class TeamChatApiTest {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "qoc.team.enabled", "true",
                    "engine.storage", "memory",
                    "engine.recovery.enabled", "false",
                    "engine.workflow.recovery.enabled", "false",
                    "engine.provider.scripted", "true",
                    "engine.instructions.enabled", "false",
                    "engine.session.retention-days", "0",
                    "engine.audit.retention-days", "0");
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
    void listsTeamsWithoutProjectWhenEnabled() {
        Assumptions.assumeTrue(implementationPresent());
        given().get("/api/teams")
                .then().statusCode(200)
                .body("$", hasSize(0));
    }

    @Test
    void ordinarySessionHasNoTeamBinding() {
        Assumptions.assumeTrue(implementationPresent());
        String sessionId = given()
                .contentType("application/json")
                .body(Map.of("agent", "build"))
                .post("/api/session")
                .then().statusCode(200)
                .extract().path("id");
        assertThat(sessionId).isNotBlank();

        given().get("/api/teams/sessions/" + sessionId)
                .then().statusCode(404);
        given().get("/api/session")
                .then().statusCode(200)
                .body("data", notNullValue());
    }

    @Test
    void invalidSessionIdIsRejected() {
        Assumptions.assumeTrue(implementationPresent());
        given().get("/api/teams/sessions/not-a-session")
                .then().statusCode(400)
                .body("code", equalTo("team_invalid"));
    }

    @Test
    void packContentIsReadableForTheTeamWizard() {
        Assumptions.assumeTrue(implementationPresent());
        Response pack = given().get("/api/teams/packs/coding-team")
                .then().statusCode(200)
                .body("id", equalTo("coding-team"))
                .body("agents", hasSize(3))
                .body("asks", hasSize(1))
                .extract().response();
        assertThat(pack.jsonPath().getString("label")).isEqualTo("Coding Team");
        assertThat(pack.jsonPath().getList("agents.slot")).contains("lead", "builder", "reviewer");
    }

    @Test
    void agentOptionsAreListedForAValidProject() {
        Assumptions.assumeTrue(implementationPresent());
        given().queryParam("project", "prj_" + "a".repeat(64))
                .get("/api/teams/agents")
                .then().statusCode(200)
                .body("$", notNullValue());
    }

    @Test
    void agentOptionsRequireAValidProject() {
        Assumptions.assumeTrue(implementationPresent());
        given().get("/api/teams/agents")
                .then().statusCode(400)
                .body("code", equalTo("team_invalid"));
        given().queryParam("project", "prj_default")
                .get("/api/teams/agents")
                .then().statusCode(400)
                .body("code", equalTo("team_invalid"));
    }

    @Test
    void unknownPackIsNotFound() {
        Assumptions.assumeTrue(implementationPresent());
        given().get("/api/teams/packs/does-not-exist")
                .then().statusCode(404);
    }

    @Test
    void hiresRequireAKnownTeam() {
        Assumptions.assumeTrue(implementationPresent());
        given().get("/api/teams/no-such-team/hires")
                .then().statusCode(404);
    }

    @Test
    void deleteRequiresAKnownTeam() {
        Assumptions.assumeTrue(implementationPresent());
        given().delete("/api/teams/no-such-team")
                .then().statusCode(404)
                .body("code", equalTo("team_not_found"));
    }
}
