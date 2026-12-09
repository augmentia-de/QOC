package de.augmentia.oc.engine.http;

import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.port.TeamChatPort;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryContributor;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Proves the API-only seam: the routes exist in every build, answer 404
 * without an implementation and 409 while the team flag is off.
 */
@QuarkusTest
class TeamExtensionWiringTest {

    @Inject
    Instance<TeamFacade> facade;

    @Inject
    Instance<TeamChatPort> chatPort;

    @Inject
    Instance<NodeContributor> contributors;

    @Inject
    Instance<NodeRegistryContributor> registries;

    private static boolean implementationPresent() {
        try {
            Class.forName("de.augmentia.qoc.team.quarkus.TeamBeans");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Test
    void teamRoutesAre404WithoutImplementationAnd409WhileDisabled() {
        String project = "prj_" + "a".repeat(64);
        if (implementationPresent()) {
            given().get("/api/teams?project=" + project)
                    .then().statusCode(409)
                    .body("code", equalTo("team_disabled"));
            given().get("/api/teams")
                    .then().statusCode(409)
                    .body("code", equalTo("team_disabled"));
        } else {
            given().get("/api/teams?project=" + project)
                    .then().statusCode(404);
            given().get("/api/teams")
                    .then().statusCode(404);
        }
    }

    @Test
    void extensionBeansAreVisibleWhenPresent() {
        if (!implementationPresent()) {
            assertThat(facade.isResolvable()).isFalse();
            return;
        }
        assertThat(facade.isResolvable()).isTrue();
        assertThat(chatPort.isResolvable()).isTrue();
        assertThat(contributors.stream().anyMatch(c -> "team".equals(c.contributorId()))).isTrue();
        assertThat(registries.stream().count()).isGreaterThanOrEqualTo(1);
    }
}
