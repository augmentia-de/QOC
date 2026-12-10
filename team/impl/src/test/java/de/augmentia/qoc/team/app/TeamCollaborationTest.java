package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamSession;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeamCollaborationTest {

    private final TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
    private final TeamStore store = de.augmentia.qoc.team.adapter.TeamStoreFactory.inMemory(clock);
    private final TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
    private final TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
    private final TeamTestSupport.RecordingSink sink = new TeamTestSupport.RecordingSink();
    private final TeamFacade facade = TeamFacadeFactory.create(store, directory, sessions,
            new TeamTestSupport.FakeMessages(), sink, clock, () -> true);

    private AgentId lead = directory.add("Lead");
    private AgentId architect = directory.add("Architect");
    private AgentId tester = directory.add("Tester");

    private de.augmentia.qoc.team.api.TeamResult createTeam(String name) {
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), name, "", null,
                List.of(new TeamMember(lead, "lead", true),
                        new TeamMember(architect, "architecture", false),
                        new TeamMember(tester, "testing", false)),
                null, null, TeamPolicy.defaults(), "", null);
        return facade.apply(spec, null, TeamTestSupport.OWNER);
    }

    @Test
    void disabledFacadeRejectsEveryOperation() {
        TeamFacade disabled = TeamFacadeFactory.create(store, directory, sessions,
                new TeamTestSupport.FakeMessages(), sink, clock, () -> false);
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), "T", "", null,
                List.of(new TeamMember(lead, "lead", true)), null, null,
                TeamPolicy.defaults(), "", null);
        assertThatThrownBy(() -> disabled.preview(spec, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Disabled.class);
        assertThatThrownBy(() -> disabled.list(TeamTestSupport.project(), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Disabled.class);
        assertThatThrownBy(() -> disabled.openSession(new de.augmentia.qoc.team.api.TeamId("x"),
                TeamTestSupport.OWNER)).isInstanceOf(TeamError.Disabled.class);
        assertThat(disabled.sessionOf(SessionId.create())).isEmpty();
    }

    @Test
    void routeAnswerAndDiscussRunThroughTheFacade() {
        var team = createTeam("Collab");
        CollaborationHint hint = facade.route(team.teamId(), "how are tests run?", TeamTestSupport.OWNER);
        assertThat(hint.kind()).isEqualTo(CollaborationHint.Kind.DIRECT);
        TeamAnswer direct = facade.answer(team.teamId(), "how are tests run?", hint,
                TeamTestSupport.OWNER);
        assertThat(direct.text()).contains("answer");
        TeamAnswer discuss = facade.discuss(team.teamId(),
                "plan the architecture migration and review the tradeoffs", TeamTestSupport.OWNER);
        assertThat(discuss.contributors()).isNotEmpty();
        TeamAnswer plain = facade.answerDirect(team.teamId(), "status?", TeamTestSupport.OWNER);
        assertThat(plain.contributors()).hasSize(1);
        assertThat(sink.events).contains("team.applied");
    }

    @Test
    void deleteRemovesTeamAndOptionallyItsAgents() {
        var first = createTeam("Disposable");
        var withoutAgents = facade.delete(first.teamId(), false, TeamTestSupport.OWNER);
        assertThat(withoutAgents.deletedAgentIds()).isEmpty();
        assertThat(facade.find(first.teamId(), TeamTestSupport.OWNER)).isEmpty();
        assertThat(directory.find(lead)).isPresent();

        var second = createTeam("Disposable Two");
        var withAgents = facade.delete(second.teamId(), true, TeamTestSupport.OWNER);
        assertThat(withAgents.deletedAgentIds()).hasSize(3);
        assertThat(withAgents.keptAgentIds()).isEmpty();
        assertThat(directory.find(lead)).isEmpty();
        assertThat(sink.events).contains("team.deleted");
    }

    @Test
    void deleteRequiresTeamOwner() {
        var team = createTeam("Guarded");
        directory.mayCreate = false;
        assertThatThrownBy(() -> facade.delete(team.teamId(), false, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Forbidden.class);
        assertThat(facade.find(team.teamId(), TeamTestSupport.OWNER)).isPresent();
    }

    @Test
    void forgedSpeakerIsRejected() {
        var team = createTeam("Forged");
        CollaborationHint forged = new CollaborationHint(CollaborationHint.Kind.DIRECT,
                List.of(AgentId.create()), "forged");
        assertThatThrownBy(() -> facade.answer(team.teamId(), "hi", forged, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Forbidden.class);
    }

    @Test
    void delegateRunsSelectedSpecialist() {
        var team = createTeam("Delegating");
        TeamAnswer answer = facade.delegate(team.teamId(), "@Tester: run the tests",
                TeamTestSupport.OWNER);
        assertThat(answer.contributors()).contains(tester);
        assertThat(answer.text()).contains("answer");
        assertThat(sink.events).contains("team.delegated");
    }

    @Test
    void sessionsOpenAttachAndConflict() {
        var first = createTeam("Sessions");
        var second = createTeam("Other");
        TeamSession session = facade.openSession(first.teamId(), TeamTestSupport.OWNER);
        assertThat(facade.sessionOf(session.sessionId())).contains(session);
        TeamSession attached = facade.attachSession(first.teamId(), session.sessionId(),
                TeamTestSupport.OWNER);
        assertThat(attached.teamId()).isEqualTo(first.teamId());
        assertThatThrownBy(() -> facade.attachSession(second.teamId(), session.sessionId(),
                TeamTestSupport.OWNER)).isInstanceOf(TeamError.Conflict.class);
        assertThat(sink.events).contains("team.session.opened");
    }

    @Test
    void archivedTeamCannotOpenSessionsAndSessionsCannotAttachToArchivedTeams() {
        var team = createTeam("Archived");
        facade.undo(team.creationId(), TeamTestSupport.OWNER);
        assertThatThrownBy(() -> facade.openSession(team.teamId(), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Conflict.class);
        assertThatThrownBy(() -> facade.route(team.teamId(), "hi", TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Conflict.class);
    }

    @Test
    void attachingAForeignSessionIsForbidden() {
        var team = createTeam("Ownership");
        de.augmentia.qoc.team.api.TeamId teamId = team.teamId();
        SessionId foreign = SessionId.create();
        TeamTestSupport.FakeSessions denying = new TeamTestSupport.FakeSessions() {
            @Override
            public boolean mayAccess(SessionId session, Principal principal) {
                return false;
            }
        };
        TeamFacade strict = TeamFacadeFactory.create(store, directory, denying,
                new TeamTestSupport.FakeMessages(), sink, clock, () -> true);
        assertThatThrownBy(() -> strict.attachSession(teamId, foreign, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Forbidden.class);
    }

    @Test
    void hiringProposalAndDecisionFlow() {
        var team = createTeam("Hiring");
        HireProposal proposal = new HireProposal("DatabaseExpert", "database", "instructions",
                "auto", List.of("read"), "need help",
                Map.of("basis", "specialist", "needs", List.of("tools"),
                        "gap", "the team has no database migration expert at all"));
        var pending = facade.proposeHire(team.teamId(), proposal, TeamTestSupport.OWNER);
        assertThat(pending.accepted()).isFalse();
        var accepted = facade.decideHire(pending.hireId(), true, TeamTestSupport.OWNER);
        assertThat(accepted.accepted()).isTrue();
        assertThat(sink.events).contains("team.hire.proposed", "team.hire.decided");
        assertThatThrownBy(() -> facade.decideHire(new HireId("missing"), true,
                TeamTestSupport.OWNER)).isInstanceOf(TeamError.NotFound.class);
    }

    @Test
    void listAllReturnsTeamsAcrossProjects() {
        createTeam("All One");
        createTeam("All Two");
        assertThat(facade.listAll(TeamTestSupport.OWNER)).hasSize(2);
    }

    @Test
    void missingTeamIsNotFound() {
        assertThatThrownBy(() -> facade.route(new de.augmentia.qoc.team.api.TeamId("nope"),
                "hi", TeamTestSupport.OWNER)).isInstanceOf(TeamError.NotFound.class);
        assertThat(facade.find(new de.augmentia.qoc.team.api.TeamId("nope"),
                TeamTestSupport.OWNER)).isEmpty();
        assertThatThrownBy(() -> facade.list(null, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Invalid.class);
    }
}
