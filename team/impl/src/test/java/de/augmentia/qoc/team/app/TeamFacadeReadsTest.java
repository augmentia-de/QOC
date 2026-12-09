package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.PackView;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Read-side additions the UI needs: the pack view for the team wizard and
 * the pending-hire inbox of one team.
 */
class TeamFacadeReadsTest {

    private final TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
    private final TeamStore store = de.augmentia.qoc.team.adapter.TeamStoreFactory.inMemory(clock);
    private final TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
    private final TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
    private final TeamTestSupport.RecordingSink sink = new TeamTestSupport.RecordingSink();
    private final TeamFacade facade = TeamFacadeFactory.create(store, directory, sessions,
            new TeamTestSupport.FakeMessages(), sink, clock, () -> true,
            TeamTestSupport.packs(), null, null, null, Set.of("auto"));

    private final AgentId lead = directory.add("Lead");
    private final AgentId dev = directory.add("Dev");

    private TeamResult createTeam(String name) {
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), name, "", null,
                List.of(new TeamMember(lead, "lead", true),
                        new TeamMember(dev, "dev", false)),
                null, null, TeamPolicy.defaults(), "", false);
        return facade.apply(spec, null, TeamTestSupport.OWNER);
    }

    private static HireProposal specialistProposal() {
        return new HireProposal("new-dev", "dev", "instructions", "auto", List.of("read"),
                "need a specialist",
                Map.of("basis", "specialist", "needs", List.of("tools"),
                        "gap", "we need a dedicated database migration specialist"));
    }

    /** Delegates everything except one denied agent; proves the mayUse filter. */
    private record DenyingDirectory(AgentDirectory delegate, AgentId denied) implements AgentDirectory {
        @Override
        public Optional<AgentInfo> find(AgentId id) {
            return delegate.find(id);
        }

        @Override
        public List<AgentInfo> list(ProjectId project) {
            return delegate.list(project);
        }

        @Override
        public boolean mayUse(AgentId id, Principal principal, ProjectId project) {
            return !denied.equals(id) && delegate.mayUse(id, principal, project);
        }

        @Override
        public boolean mayCreateTeam(ProjectId project, Principal principal) {
            return delegate.mayCreateTeam(project, principal);
        }

        @Override
        public boolean exists(ProjectId project, String name) {
            return delegate.exists(project, name);
        }

        @Override
        public AgentId create(NewAgent agent, Principal principal) {
            return delegate.create(agent, principal);
        }

        @Override
        public boolean remove(AgentId id, Principal principal) {
            return delegate.remove(id, principal);
        }

        @Override
        public boolean hasNewWork(AgentId id, Instant since) {
            return delegate.hasNewWork(id, since);
        }
    }

    @Test
    void packViewExposesSlotsAsksAndCounts() {
        PackView pack = facade.pack("test-pack").orElseThrow();
        assertThat(pack.id()).isEqualTo("test-pack");
        assertThat(pack.label()).isEqualTo("test-pack");
        assertThat(pack.agents()).hasSize(2);
        assertThat(pack.agents().get(0).slot()).isEqualTo("lead");
        assertThat(pack.agents().get(0).lead()).isTrue();
        assertThat(pack.agents().get(1).lead()).isFalse();
        assertThat(pack.agents().get(1).name()).isEqualTo("PackDev");
        assertThat(pack.asks()).isEmpty();
        assertThat(pack.skillCount()).isZero();
        assertThat(pack.routineCount()).isZero();
    }

    @Test
    void unknownOrBlankPackIsEmpty() {
        assertThat(facade.pack("missing")).isEmpty();
        assertThat(facade.pack("  ")).isEmpty();
        assertThat(facade.pack(null)).isEmpty();
    }

    @Test
    void disabledFacadeRejectsPackAndHires() {
        TeamFacade disabled = TeamFacadeFactory.create(store, directory, sessions,
                new TeamTestSupport.FakeMessages(), sink, clock, () -> false,
                TeamTestSupport.packs(), null, null, null, Set.of("auto"));
        assertThatThrownBy(() -> disabled.pack("test-pack"))
                .isInstanceOf(TeamError.Disabled.class);
        assertThatThrownBy(() -> disabled.hires(new TeamId("x"), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Disabled.class);
    }

    @Test
    void pendingHiresAreListedAndDecidedOnesDisappear() {
        TeamResult team = createTeam("Hires");
        var proposal = facade.proposeHire(team.teamId(), specialistProposal(), TeamTestSupport.OWNER);
        assertThat(proposal.accepted()).isFalse();

        var pending = facade.hires(team.teamId(), TeamTestSupport.OWNER);
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).hireId()).isEqualTo(proposal.hireId().value());
        assertThat(pending.get(0).name()).isEqualTo("new-dev");
        assertThat(pending.get(0).role()).isEqualTo("dev");
        assertThat(pending.get(0).status()).isEqualTo("pending");
        assertThat(pending.get(0).createdAgentId()).isEmpty();

        facade.decideHire(proposal.hireId(), false, TeamTestSupport.OWNER);
        assertThat(facade.hires(team.teamId(), TeamTestSupport.OWNER)).isEmpty();
    }

    @Test
    void hiresOfAnUnknownTeamAreNotFound() {
        assertThatThrownBy(() -> facade.hires(new TeamId("no-such-team"), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.NotFound.class);
    }

    @Test
    void agentOptionsAreFilteredByMayUse() {
        // A directory that denies the stranger proves the facade filters
        // with mayUse instead of listing the whole catalogue.
        AgentId stranger = directory.add("Stranger");
        TeamFacade filtered = TeamFacadeFactory.create(store, new DenyingDirectory(directory, stranger),
                sessions, new TeamTestSupport.FakeMessages(), sink, clock, () -> true,
                TeamTestSupport.packs(), null, null, null, Set.of("auto"));

        var options = filtered.agents(TeamTestSupport.project(), TeamTestSupport.OWNER);

        assertThat(options).extracting(AgentInfo::name).doesNotContain("Stranger");
        assertThat(options).extracting(AgentInfo::name).contains("Lead", "Dev");
        assertThat(options.getFirst().tools()).isNotNull();
    }

    @Test
    void agentOptionsNeedAProject() {
        assertThatThrownBy(() -> facade.agents(null, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Invalid.class);
    }

    @Test
    void disabledFacadeRejectsAgentOptions() {
        TeamFacade disabled = TeamFacadeFactory.create(store, directory, sessions,
                new TeamTestSupport.FakeMessages(), sink, clock, () -> false,
                TeamTestSupport.packs(), null, null, null, Set.of("auto"));
        assertThatThrownBy(() -> disabled.agents(TeamTestSupport.project(), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Disabled.class);
    }
}
