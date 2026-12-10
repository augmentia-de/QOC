package de.augmentia.qoc.team.app;

import de.augmentia.qoc.team.adapter.TeamStoreFactory;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamPreview;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSession;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.api.TeamView;
import de.augmentia.qoc.team.api.UndoResult;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeamProvisionerTest {

    private TeamStore store(TeamTestSupport.MutableClock clock) {
        return TeamStoreFactory.inMemory(clock);
    }

    private TeamSpec spec(de.augmentia.oc.engine.core.model.AgentId lead) {
        return new TeamSpec(TeamTestSupport.project(), "Core Team", "description", null,
                List.of(new TeamMember(lead, "lead", true)), null, null,
                TeamPolicy.defaults(), "", null);
    }

    @Test
    void applyCreatesTeamAndMembersAndIsIdempotent() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);

        TeamSpec spec = spec(lead);
        IdempotencyKey key = new IdempotencyKey("key-1");
        TeamResult first = provisioner.apply(spec, key, TeamTestSupport.OWNER);
        TeamResult second = provisioner.apply(spec, key, TeamTestSupport.OWNER);

        assertThat(first.teamId()).isEqualTo(second.teamId());
        assertThat(store.list(TeamTestSupport.project())).hasSize(1);
        assertThat(store.members(first.teamId())).hasSize(1);
        assertThat(store.creation(first.creationId()).orElseThrow().status()).isEqualTo("applied");
    }

    @Test
    void idempotencyKeyWithAnotherBodyConflicts() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);
        IdempotencyKey key = new IdempotencyKey("key-1");
        provisioner.apply(spec(lead), key, TeamTestSupport.OWNER);

        TeamSpec changed = new TeamSpec(TeamTestSupport.project(), "Other", "description", null,
                List.of(new TeamMember(lead, "lead", true)), null, null,
                TeamPolicy.defaults(), "", null);
        assertThatThrownBy(() -> provisioner.apply(changed, key, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Conflict.class);
    }

    @Test
    void duplicateActiveTeamNameInSameProjectConflicts() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);
        provisioner.apply(spec(lead), null, TeamTestSupport.OWNER);

        TeamSpec sameName = new TeamSpec(TeamTestSupport.project(), "CORE TEAM", "other", null,
                List.of(new TeamMember(lead, "lead", true)), null, null,
                TeamPolicy.defaults(), "", null);
        assertThatThrownBy(() -> provisioner.apply(sameName, null, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Conflict.class)
                .hasMessageContaining("already exists");
        assertThat(store.list(TeamTestSupport.project())).hasSize(1);
    }

    @Test
    void failedCreationCompensatesAgents() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        directory.failOnCreate = 1;
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                TeamTestSupport.packs(), new TeamPackValidator(), null, null, clock);

        assertThatThrownBy(() -> provisioner.apply(packSpec(), new IdempotencyKey("k"),
                TeamTestSupport.OWNER)).isInstanceOf(IllegalStateException.class);
        assertThat(directory.removed).hasSize(1);
        assertThat(store.list(TeamTestSupport.project())).isEmpty();
        assertThat(store.creation(new de.augmentia.qoc.team.api.CreationId("missing"))).isEmpty();
    }

    @Test
    void packApplyCreatesLeadAndMembers() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                TeamTestSupport.packs(), new TeamPackValidator(), null, null, clock);
        TeamResult result = provisioner.apply(packSpec(), new IdempotencyKey("pack"),
                TeamTestSupport.OWNER);
        assertThat(result.createdAgentIds()).hasSize(2);
        assertThat(store.members(result.teamId())).hasSize(2);
        assertThat(store.members(result.teamId())).anyMatch(TeamMember::lead);
    }

    private TeamSpec packSpec() {
        return new TeamSpec(TeamTestSupport.project(), "Pack Team", "", 
                de.augmentia.oc.engine.core.model.Option.some("test-pack"),
                List.of(), null, null, TeamPolicy.defaults(), "", null);
    }

    @Test
    void previewRejectsMembersAndPackTogetherAndMissingLead() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var first = directory.add("one");
        var second = directory.add("two");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);

        TeamSpec noLead = new TeamSpec(TeamTestSupport.project(), "T", "", null,
                List.of(new TeamMember(first, "a", false), new TeamMember(second, "b", false)),
                null, null, TeamPolicy.defaults(), "", null);
        assertThat(provisioner.preview(noLead, TeamTestSupport.OWNER).ok()).isFalse();
        assertThat(provisioner.preview(noLead, TeamTestSupport.OWNER).errors())
                .anyMatch(e -> e.contains("exactly one"));

        TeamSpec missing = new TeamSpec(TeamTestSupport.project(), "T", "", null,
                List.of(new TeamMember(de.augmentia.oc.engine.core.model.AgentId.create(), "a", true)),
                null, null, TeamPolicy.defaults(), "", null);
        assertThat(provisioner.preview(missing, TeamTestSupport.OWNER).errors())
                .anyMatch(e -> e.contains("unknown agent"));
    }

    @Test
    void packAgentsArePersistentAndOverridesReachThePlan() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                TeamTestSupport.packs(), new TeamPackValidator(), null, null, clock);
        TeamSpec spec = new TeamSpec(TeamTestSupport.project(), "Pack Team", "",
                de.augmentia.oc.engine.core.model.Option.some("test-pack"),
                List.of(), null, null, TeamPolicy.defaults(), "",
                Map.of("lead", new TeamSpec.SlotOverride("Custom lead prompt",
                        List.of("read", "write"))));

        TeamPreview preview = provisioner.preview(spec, TeamTestSupport.OWNER);
        assertThat(preview.requiresApproval()).isFalse();
        assertThat(preview.agents()).anyMatch(a -> a.slot().equals("lead")
                && a.prompt().equals("Custom lead prompt")
                && a.tools().equals(List.of("read", "write")));
        assertThat(preview.agents()).anyMatch(a -> a.slot().equals("dev")
                && a.tools().equals(TeamProvisioner.DEFAULT_AGENT_TOOLS));

        provisioner.apply(spec, new IdempotencyKey("pack-override"), TeamTestSupport.OWNER);
        assertThat(directory.created).allMatch(NewAgent::persistent);
        assertThat(directory.created).anyMatch(a -> a.persona().equals("Custom lead prompt"));
    }

    @Test
    void nonOwnerCannotApply() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        directory.mayCreate = false;
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);
        assertThatThrownBy(() -> provisioner.apply(spec(lead), null, TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Forbidden.class);
    }

    @Test
    void undoRemovesUnusedAgentsAndArchivesTeam() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);
        TeamResult result = provisioner.apply(spec(lead), null, TeamTestSupport.OWNER);

        TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
        de.augmentia.qoc.team.api.TeamFacade facade = facade(store, directory, sessions, clock);
        TeamSession session = facade.openSession(result.teamId(), TeamTestSupport.OWNER);

        UndoResult undo = facade.undo(result.creationId(), TeamTestSupport.OWNER);
        assertThat(undo.undone()).isTrue();
        assertThat(store.find(result.teamId()).orElseThrow().archived()).isTrue();
        assertThat(store.session(session.sessionId()).orElseThrow().archived()).isTrue();
        assertThat(store.creation(result.creationId()).orElseThrow().status()).isEqualTo("undone");
    }

    @Test
    void undoKeepsAgentsThatDidWork() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                TeamTestSupport.packs(), new TeamPackValidator(), null, null, clock);
        TeamResult result = provisioner.apply(packSpec(), null, TeamTestSupport.OWNER);
        directory.hasNewWork = true;
        TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
        de.augmentia.qoc.team.api.TeamFacade facade = facade(store, directory, sessions, clock);
        UndoResult undo = facade.undo(result.creationId(), TeamTestSupport.OWNER);
        assertThat(undo.kept()).containsExactlyElementsOf(
                result.createdAgentIds().stream().map(de.augmentia.oc.engine.core.model.AgentId::value).toList());
        assertThat(directory.removed).isEmpty();
    }

    @Test
    void undoAfterWindowConflicts() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);
        TeamResult result = provisioner.apply(spec(lead), null, TeamTestSupport.OWNER);
        clock.advance(java.time.Duration.ofHours(25));
        TeamTestSupport.FakeSessions sessions = new TeamTestSupport.FakeSessions();
        de.augmentia.qoc.team.api.TeamFacade facade = facade(store, directory, sessions, clock);
        assertThatThrownBy(() -> facade.undo(result.creationId(), TeamTestSupport.OWNER))
                .isInstanceOf(TeamError.Conflict.class);
    }

    private de.augmentia.qoc.team.api.TeamFacade facade(TeamStore store,
                                                        TeamTestSupport.FakeDirectory directory,
                                                        TeamTestSupport.FakeSessions sessions,
                                                        TeamTestSupport.MutableClock clock) {
        return TeamFacadeFactory.create(store, directory, sessions,
                new TeamTestSupport.FakeMessages(), new TeamTestSupport.RecordingSink(), clock,
                () -> true);
    }

    @Test
    void findAndListHideArchivedTeams() {
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamStore store = store(clock);
        TeamTestSupport.FakeDirectory directory = new TeamTestSupport.FakeDirectory();
        var lead = directory.add("lead");
        TeamProvisioner provisioner = new TeamProvisioner(store, directory,
                null, new TeamPackValidator(), null, null, clock);
        TeamResult result = provisioner.apply(spec(lead), null, TeamTestSupport.OWNER);
        de.augmentia.qoc.team.api.TeamFacade facade = facade(store, directory,
                new TeamTestSupport.FakeSessions(), clock);
        TeamView view = facade.find(result.teamId(), TeamTestSupport.OWNER).orElseThrow();
        assertThat(view.name()).isEqualTo("Core Team");
        facade.undo(result.creationId(), TeamTestSupport.OWNER);
        assertThat(facade.list(TeamTestSupport.project(), TeamTestSupport.OWNER)).isEmpty();
    }
}
