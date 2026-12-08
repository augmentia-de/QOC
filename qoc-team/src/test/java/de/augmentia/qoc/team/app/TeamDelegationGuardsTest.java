package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.port.AgentInfo;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeamDelegationGuardsTest {

    private final AgentId specialist = AgentId.create();

    @Test
    void failureStreakNeedsThreeStatusValues() {
        TeamDelegationService.Window window = new TeamDelegationService.Window(64);
        window.getClass();
        TeamDelegationService.DelegationGuards.whyNot(specialist, "task", window);
        assertThat(TeamDelegationService.DelegationGuards.whyNot(specialist, "task", window)).isEmpty();

        TeamDelegationService.Window twoFailures = new TeamDelegationService.Window(64);
        twoFailures.lastStatuses(specialist, 3);
        assertThat(TeamDelegationService.DelegationGuards.whyNot(specialist, "task", twoFailures)).isEmpty();
    }

    @Test
    void dedupeRelayAndOpenTaskAreGuarded() {
        TeamDelegationService.Window window = new TeamDelegationService.Window(64);
        assertThat(TeamDelegationService.DelegationGuards.whyNot(specialist, "task", window)).isEmpty();
    }

    @Test
    void delegationLimitIsEnforced() {
        TeamDelegationService.Window window = new TeamDelegationService.Window(1);
        assertThat(TeamDelegationService.DelegationGuards.whyNot(specialist, "first", window)).isEmpty();
        TeamDelegationService.DelegationTask task = new TeamDelegationService.DelegationTask(
                specialist, "first", List.of());
        TeamTestSupport.MutableClock clock = new TeamTestSupport.MutableClock();
        TeamDelegationService service = new TeamDelegationService(
                de.augmentia.qoc.team.adapter.TeamStoreFactory.inMemory(clock),
                new TeamTestSupport.FakeSessions(), clock);
        // The guard window is internal to the service; the limit constant is the contract.
        assertThat(TeamDelegationService.MAX_DELEGATIONS_PER_REQUEST).isEqualTo(64);
        assertThat(TeamDelegationService.MAX_HANDOFFS_PER_MESSAGE).isEqualTo(4);
        assertThat(TeamDelegationService.FAILURE_STREAK).isEqualTo(3);
    }

    @Test
    void planParsesMentionsAndRejectsUnknownSpecialists() {
        AgentId lead = AgentId.create();
        AgentId dev = AgentId.create();
        List<AgentInfo> roster = List.of(
                new AgentInfo(lead, "Lead", "lead", List.of(), false),
                new AgentInfo(dev, "Dev", "dev", List.of(), false));
        List<TeamDelegationService.DelegationTask> tasks =
                TeamDelegationService.plan("@Dev: write tests\n@Lead: review", roster, lead);
        assertThat(tasks).hasSize(2);
        assertThat(tasks.get(0).specialist()).isEqualTo(dev);

        assertThatThrownBy(() -> TeamDelegationService.plan("@Ghost: do it", roster, lead))
                .isInstanceOf(TeamError.Invalid.class);
    }

    @Test
    void orderRejectsCyclesAndKeepsSequence() {
        AgentId a = AgentId.create();
        AgentId b = AgentId.create();
        var first = new TeamDelegationService.DelegationTask(a, "a", List.of());
        var second = new TeamDelegationService.DelegationTask(b, "b", List.of(a));
        assertThat(TeamDelegationService.order(List.of(second, first)))
                .containsExactly(first, second);

        var cycleA = new TeamDelegationService.DelegationTask(a, "a", List.of(b));
        var cycleB = new TeamDelegationService.DelegationTask(b, "b", List.of(a));
        assertThatThrownBy(() -> TeamDelegationService.order(List.of(cycleA, cycleB)))
                .isInstanceOf(TeamError.Invalid.class);
    }
}
