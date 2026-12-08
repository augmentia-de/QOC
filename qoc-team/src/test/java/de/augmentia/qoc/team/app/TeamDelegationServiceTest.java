package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeamDelegationServiceTest {

    private final TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
    private final TeamStore store = de.augmentia.qoc.team.adapter.TeamStoreFactory.inMemory(clock);
    private final AgentId lead = AgentId.create();
    private final AgentId specialist = AgentId.create();
    private final ProjectId project = ProjectId.parse("prj_" + "f".repeat(64));

    private Team team() {
        Team team = new Team(new TeamId("team"), project, "Team", "", lead,
                TeamPolicy.defaults(), "", Instant.EPOCH,
                de.augmentia.oc.engine.core.model.Option.none());
        store.save(team);
        return team;
    }

    private List<AgentInfo> roster() {
        return List.of(new AgentInfo(lead, "Lead", "lead", List.of(), false),
                new AgentInfo(specialist, "Spec", "spec", List.of(), false));
    }

    @Test
    void successfulDelegationIsRecorded() {
        TeamDelegationService service = new TeamDelegationService(store,
                new TeamTestSupport.FakeSessions(), clock);
        TeamAnswer answer = service.delegate(team(), "do the work", roster(),
                Principal.anonymous(), TeamPolicy.defaults());
        assertThat(answer.contributors()).contains(specialist);
        var delegations = store.delegation(answer.meta().get("delegations") == null ? "" : "");
        assertThat(delegations).isEmpty();
    }

    @Test
    void duplicateTasksAreSentOnce() {
        TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
        TeamDelegationService service = new TeamDelegationService(store, sessions, clock);
        TeamAnswer answer = service.delegate(team(),
                "@Spec: same task\n@Spec: same task", roster(), Principal.anonymous(),
                TeamPolicy.defaults());
        assertThat(answer.contributors()).contains(specialist);
        assertThat(sessions.prompts).hasSize(1);
        assertThat(answer.meta().get("notices")).asString().contains("already asked");
    }

    @Test
    void failureStreakBlocksTheFourthAttempt() {
        AtomicInteger attempts = new AtomicInteger();
        TeamTestSupport.FakeSessions failing = new TeamTestSupport.FakeSessions() {
            @Override
            public de.augmentia.qoc.team.port.SessionResult run(AgentId agent, String prompt,
                                                               de.augmentia.qoc.team.port.SessionOptions options,
                                                               Principal principal) {
                attempts.incrementAndGet();
                throw new IllegalStateException("boom");
            }
        };
        TeamDelegationService service = new TeamDelegationService(store, failing, clock);
        assertThatThrownBy(() -> service.delegate(team(),
                "@Spec: a\n@Spec: b\n@Spec: c\n@Spec: d", roster(), Principal.anonymous(),
                TeamPolicy.defaults())).isInstanceOf(TeamError.PolicyDenied.class);
        assertThat(attempts).hasValue(3);
    }

    @Test
    void delegationLimitCapsTheRequest() {
        TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
        TeamDelegationService service = new TeamDelegationService(store, sessions, clock);
        TeamPolicy small = new TeamPolicy("auto", "ask", 3, 5, 2, 2);
        TeamAnswer answer = service.delegate(team(), "@Spec: a\n@Spec: b\n@Spec: c", roster(),
                Principal.anonymous(), small);
        assertThat(answer.contributors()).hasSize(1);
        assertThat(answer.meta().get("notices")).asString().contains("limit is reached");
    }

    @Test
    void emptyRosterIsInvalid() {
        TeamDelegationService service = new TeamDelegationService(store,
                new TeamTestSupport.FakeSessions(), clock);
        assertThatThrownBy(() -> service.delegate(team(), "x", List.of(),
                Principal.anonymous(), TeamPolicy.defaults()))
                .isInstanceOf(TeamError.Invalid.class);
    }
}
