package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.DecisionRequest;
import de.augmentia.oc.engine.core.model.DecisionResult;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.port.AgentInfo;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TeamRouterTest {

    private final AgentId lead = AgentId.create();
    private final AgentId architect = AgentId.create();
    private final AgentId tester = AgentId.create();
    private final ProjectId project = ProjectId.parse("prj_" + "d".repeat(64));

    private Team team() {
        return new Team(new TeamId("t"), project, "Team", "", lead, TeamPolicy.defaults(),
                "", Instant.EPOCH, de.augmentia.oc.engine.core.model.Option.none());
    }

    private List<AgentInfo> roster() {
        return List.of(
                new AgentInfo(lead, "Lead", "leader", List.of(), false),
                new AgentInfo(architect, "Architect", "architecture", List.of(), false),
                new AgentInfo(tester, "Tester", "testing", List.of(), false));
    }

    @Test
    void simpleQuestionRoutesDirectToSpecialist() {
        TeamRouter router = new TeamRouter(null);
        CollaborationHint hint = router.route(team(), roster(), "how do the tests run?", TeamPolicy.defaults());
        assertThat(hint.kind()).isEqualTo(CollaborationHint.Kind.DIRECT);
        assertThat(hint.suggestedSpeakers()).hasSize(1);
    }

    @Test
    void complexQuestionRoutesToBoundedDiscussionWithLead() {
        TeamRouter router = new TeamRouter(null);
        CollaborationHint hint = router.route(team(), roster(),
                "plan the architecture migration and review the tradeoffs", TeamPolicy.defaults());
        assertThat(hint.kind()).isEqualTo(CollaborationHint.Kind.DISCUSS);
        assertThat(hint.suggestedSpeakers()).contains(lead);
        assertThat(hint.suggestedSpeakers().size()).isLessThanOrEqualTo(3);
    }

    @Test
    void policyCanForceDirectOrDelegate() {
        TeamRouter router = new TeamRouter(null);
        TeamPolicy direct = new TeamPolicy("direct", "ask", 3, 5, 2, 64);
        assertThat(router.route(team(), roster(), "plan architecture", direct).kind())
                .isEqualTo(CollaborationHint.Kind.DIRECT);
        TeamPolicy delegate = new TeamPolicy("delegate", "ask", 3, 5, 2, 64);
        assertThat(router.route(team(), roster(), "plan architecture", delegate).kind())
                .isEqualTo(CollaborationHint.Kind.DELEGATE);
    }

    @Test
    void decisionModelAnswerIsParsedAgainstRoster() {
        DecisionModel model = request -> new DecisionResult("team_route",
                "discuss with Architect and Tester", List.of(), List.of(), 1, false, 1);
        TeamRouter router = new TeamRouter(model);
        CollaborationHint hint = router.route(team(), roster(), "anything", TeamPolicy.defaults());
        assertThat(hint.kind()).isEqualTo(CollaborationHint.Kind.DISCUSS);
        assertThat(hint.suggestedSpeakers()).containsExactly(lead, architect, tester);
    }

    @Test
    void brokenDecisionModelFallsBackToHeuristic() {
        DecisionModel model = new DecisionModel() {
            @Override
            public DecisionResult decide(DecisionRequest request) {
                throw new IllegalStateException("offline");
            }
        };
        TeamRouter router = new TeamRouter(model);
        CollaborationHint hint = router.route(team(), roster(), "how are tests run?", TeamPolicy.defaults());
        assertThat(hint.kind()).isEqualTo(CollaborationHint.Kind.DIRECT);
    }

    @Test
    void singleAgentTeamAlwaysRoutesDirect() {
        TeamRouter router = new TeamRouter(null);
        List<AgentInfo> only = List.of(new AgentInfo(lead, "Lead", "leader", List.of(), false));
        CollaborationHint hint = router.route(team(), only, "plan architecture", TeamPolicy.defaults());
        assertThat(hint.kind()).isEqualTo(CollaborationHint.Kind.DIRECT);
        assertThat(hint.suggestedSpeakers()).containsExactly(lead);
    }
}
