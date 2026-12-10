package de.augmentia.qoc.host;

import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.port.TeamChatPort;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryContributor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Ported from the Quarkus host: the team routes exist in every build, answer
 * 404 without an implementation and 409 while the team flag is off.
 */
class TeamExtensionWiringTest extends SpringHttpTestSupport {

    @Autowired
    ObjectProvider<TeamFacade> facade;

    @Autowired
    ObjectProvider<TeamChatPort> chatPort;

    @Autowired
    ObjectProvider<NodeContributor> contributors;

    @Autowired
    ObjectProvider<NodeRegistryContributor> registries;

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
            assertThat(facade.getIfAvailable()).isNull();
            return;
        }
        assertThat(facade.getIfAvailable()).isNotNull();
        assertThat(chatPort.getIfAvailable()).isNotNull();
        assertThat(contributors.orderedStream().anyMatch(c -> "team".equals(c.contributorId()))).isTrue();
        assertThat(registries.stream().count()).isGreaterThanOrEqualTo(1);
    }
}
