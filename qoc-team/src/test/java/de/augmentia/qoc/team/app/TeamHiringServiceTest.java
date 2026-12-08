package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeamHiringServiceTest {

    private final TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
    private final TeamStore store = de.augmentia.qoc.team.adapter.TeamStoreFactory.inMemory(clock);
    private final TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
    private final TeamTestSupport.FakeMessages messages = new TeamTestSupport.FakeMessages();
    private final AgentId lead = directory.add("lead");
    private final TeamId teamId = new TeamId("team-1");

    private Team team(String hiringMode) {
        Team team = new Team(teamId, TeamTestSupport.project(), "Team", "", lead,
                new TeamPolicy("auto", hiringMode, 3, 5, 2, 64), "", Instant.EPOCH,
                de.augmentia.oc.engine.core.model.Option.none());
        store.save(team);
        store.saveMember(teamId, lead, "lead", true);
        return team;
    }

    private HireProposal specialistProposal() {
        return new HireProposal("new-dev", "dev", "instructions", "auto", List.of("read"),
                "need a specialist",
                Map.of("basis", "specialist", "needs", List.of("tools"),
                        "gap", "we need a dedicated database migration specialist"));
    }

    @Test
    void specialistEvidenceNeedsGapAndNeeds() {
        Team team = team("ask");
        TeamHiringService service = new TeamHiringService(store, directory, messages, clock);
        assertThatThrownBy(() -> service.propose(team, new HireProposal("x", "dev", "", "auto",
                List.of(), "", Map.of("basis", "specialist", "needs", List.of("tools"),
                "gap", "short")), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Invalid.class);
    }

    @Test
    void repeatedEvidenceVerifiesPersonMessages() {
        Team team = team("ask");
        TeamHiringService service = new TeamHiringService(store, directory, messages, clock);
        List<String> ids = List.of(MessageId.create().value(), MessageId.create().value(),
                MessageId.create().value());
        var decision = service.propose(team, new HireProposal("x", "dev", "", "auto", List.of(),
                "", Map.of("basis", "repeated", "similar_requests", ids)), TeamTestSupport.OWNER);
        assertThat(decision.accepted()).isFalse();
        assertThat(decision.hireId()).isNotNull();

        messages.person.set(false);
        assertThatThrownBy(() -> service.propose(team, new HireProposal("y", "dev", "", "auto",
                List.of(), "", Map.of("basis", "repeated", "similar_requests", ids)),
                TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Invalid.class);
    }

    @Test
    void askModeKeepsProposalPendingAndAcceptCreatesAgent() {
        Team team = team("ask");
        TeamHiringService service = new TeamHiringService(store, directory, messages, clock);
        var pending = service.propose(team, specialistProposal(), TeamTestSupport.OWNER);
        assertThat(pending.accepted()).isFalse();
        assertThat(store.hire(pending.hireId()).orElseThrow().status()).isEqualTo("pending");

        var accepted = service.decide(pending.hireId(), true, TeamTestSupport.OWNER);
        assertThat(accepted.accepted()).isTrue();
        assertThat(accepted.createdAgentIds()).hasSize(1);
        assertThat(store.hire(pending.hireId()).orElseThrow().status()).isEqualTo("accepted");
        assertThat(store.members(teamId)).hasSize(2);
    }

    @Test
    void denyStoresDenialMemoryAndBlocksSameRole() {
        Team team = team("ask");
        TeamHiringService service = new TeamHiringService(store, directory, messages, clock);
        var pending = service.propose(team, specialistProposal(), TeamTestSupport.OWNER);
        service.decide(pending.hireId(), false, TeamTestSupport.OWNER);
        assertThat(store.denial(teamId, "dev")).isPresent();
        assertThatThrownBy(() -> service.propose(team, specialistProposal(), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.PolicyDenied.class);
    }

    @Test
    void autoModeAcceptsWithinCap() {
        Team team = team("auto");
        TeamHiringService service = new TeamHiringService(store, directory, messages, clock);
        var decision = service.propose(team, specialistProposal(), TeamTestSupport.OWNER);
        assertThat(decision.accepted()).isTrue();
        assertThat(store.hire(decision.hireId()).orElseThrow().status()).isEqualTo("auto_accepted");
    }

    @Test
    void teamSizeLimitIsEnforced() {
        Team team = team("ask");
        for (int i = 0; i < 5; i++) {
            store.saveMember(teamId, AgentId.create(), "dev" + i, false);
        }
        TeamHiringService service = new TeamHiringService(store, directory, messages, clock);
        assertThatThrownBy(() -> service.propose(team, specialistProposal(), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.PolicyDenied.class);
    }
}
