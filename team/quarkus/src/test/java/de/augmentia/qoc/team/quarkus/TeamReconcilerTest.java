package de.augmentia.qoc.team.quarkus;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.adapter.TeamStoreFactory;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TeamReconcilerTest {

    private final ProjectId project = ProjectId.parse("prj_" + "a".repeat(64));
    private final AgentId lead = AgentId.create();
    private final TeamStore store = TeamStoreFactory.inMemory(Instant::now);
    private final List<AgentId> removed = new ArrayList<>();

    private final AgentDirectory agents = new AgentDirectory() {
        @Override
        public Optional<AgentInfo> find(AgentId id) {
            return Optional.empty();
        }

        @Override
        public List<AgentInfo> list(ProjectId projectId) {
            return List.of();
        }

        @Override
        public boolean mayUse(AgentId id, Principal principal, ProjectId projectId) {
            return false;
        }

        @Override
        public boolean mayCreateTeam(ProjectId projectId, Principal principal) {
            return false;
        }

        @Override
        public boolean exists(ProjectId projectId, String name) {
            return false;
        }

        @Override
        public AgentId create(NewAgent agent, Principal principal) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean remove(AgentId id, Principal principal) {
            removed.add(id);
            return true;
        }

        @Override
        public boolean hasNewWork(AgentId id, Instant since) {
            return false;
        }
    };

    private TeamReconciler reconciler() {
        TeamReconciler reconciler = new TeamReconciler();
        reconciler.store = store;
        reconciler.agents = agents;
        return reconciler;
    }

    private TeamCreation creation(String id, TeamId teamId, List<AgentId> created) {
        TeamResult result = new TeamResult(teamId, created, List.of(), List.of(), new CreationId(id + "-c"));
        TeamCreation creation = new TeamCreation(new CreationId(id), teamId, "sha", result,
                "pending", Instant.now(), Instant.now().plusSeconds(3600));
        store.saveCreation(creation);
        return creation;
    }

    @Test
    void pendingCreationWithTeamBecomesApplied() {
        TeamId teamId = new TeamId("team-1");
        store.save(new Team(teamId, project, "Team", "", lead, TeamPolicy.defaults(),
                "", Instant.now(), Option.none()));
        creation("c1", teamId, List.of());
        assertThat(reconciler().reconcile()).isEqualTo(1);
        assertThat(store.creation(new CreationId("c1")).orElseThrow().status()).isEqualTo("applied");
    }

    @Test
    void pendingCreationWithoutTeamBecomesFailedAndCleansAgents() {
        TeamId missing = new TeamId("team-missing");
        AgentId created = AgentId.create();
        creation("c2", missing, List.of(created));
        assertThat(reconciler().reconcile()).isEqualTo(1);
        assertThat(store.creation(new CreationId("c2")).orElseThrow().status()).isEqualTo("failed");
        assertThat(removed).containsExactly(created);
    }

    @Test
    void reconcileIsIdempotent() {
        TeamId teamId = new TeamId("team-2");
        store.save(new Team(teamId, project, "Team", "", lead, TeamPolicy.defaults(),
                "", Instant.now(), Option.none()));
        creation("c3", teamId, List.of());
        assertThat(reconciler().reconcile()).isEqualTo(1);
        assertThat(reconciler().reconcile()).isZero();
    }
}
