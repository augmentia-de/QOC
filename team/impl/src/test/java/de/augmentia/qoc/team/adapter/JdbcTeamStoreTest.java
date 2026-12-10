package de.augmentia.qoc.team.adapter;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamDelegation;
import de.augmentia.qoc.team.domain.TeamHire;
import de.augmentia.qoc.team.store.TeamSessionRow;
import de.augmentia.qoc.team.store.TeamStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcTeamStoreTest {

    private TeamStore store;
    private ProjectId project;
    private AgentId lead;

    @BeforeEach
    void setUp() throws Exception {
        Path file = Files.createTempFile("qoc-team-", ".db");
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl("jdbc:sqlite:" + file);
        migrate(dataSource);
        store = TeamStoreFactory.jdbc(dataSource);
        project = ProjectId.parse("prj_" + "c".repeat(64));
        lead = AgentId.create();
    }

    private static void migrate(DataSource dataSource) throws Exception {
        try (InputStream in = JdbcTeamStoreTest.class.getResourceAsStream("/db/migration-sqlite/V100__team.sql")) {
            assertThat(in).isNotNull();
            String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String script = sql.lines()
                    .filter(line -> !line.trim().startsWith("--"))
                    .collect(java.util.stream.Collectors.joining("\n"));
            try (Connection c = dataSource.getConnection()) {
                for (String part : script.split(";")) {
                    if (part.isBlank()) continue;
                    try (Statement statement = c.createStatement()) {
                        statement.execute(part);
                    }
                }
            }
        }
    }

    private Team team() {
        return new Team(new TeamId("team-1"), project, "Team", "desc", lead,
                TeamPolicy.defaults(), "hint", Instant.parse("2026-12-08T10:00:00Z"), Option.none());
    }

    @Test
    void teamCrudAndMembers() {
        Team team = team();
        store.save(team);
        assertThat(store.find(team.id()).orElseThrow().name()).isEqualTo("Team");
        assertThat(store.list(project)).hasSize(1);
        assertThat(store.list(null)).hasSize(1);
        store.saveMember(team.id(), lead, "lead", true);
        AgentId dev = AgentId.create();
        store.saveMember(team.id(), dev, "dev", false);
        assertThat(store.members(team.id())).hasSize(2);
        assertThat(store.members(team.id())).anyMatch(m -> m.lead() && m.agentId().equals(lead));

        store.archive(team.id(), Instant.now());
        assertThat(store.find(team.id()).orElseThrow().archived()).isTrue();
    }

    @Test
    void duplicateActiveNameIsATypedConflict() {
        store.save(team());
        Team second = new Team(new TeamId("team-2"), project, "team", "desc", lead,
                TeamPolicy.defaults(), "", Instant.now(), Option.none());
        assertThatThrownBy(() -> store.save(second))
                .isInstanceOf(TeamError.Conflict.class);
    }

    @Test
    void deleteRemovesTeamScopedRowsButKeepsCreations() {
        Team team = team();
        store.save(team);
        store.saveMember(team.id(), lead, "lead", true);
        SessionId session = SessionId.create();
        store.saveSession(new TeamSessionRow(session, team.id(), Instant.now(), Option.none()));
        store.saveDelegation(new TeamDelegation("d-1", team.id(), lead, AgentId.create(),
                null, null, "do it", "running", "", 0, 0, "", Instant.now(), Instant.now()));
        store.saveHire(new TeamHire(new HireId("h-1"), team.id(), "owner", "new", "dev",
                "instructions", "auto", List.of("read"), Map.of(), "pending", null,
                Instant.now(), null, null));
        store.saveDenial(team.id(), "dev", "new", Instant.now());
        TeamResult result = new TeamResult(team.id(), List.of(lead), List.of(), List.of(),
                new CreationId("creation-1"));
        store.saveCreation(new TeamCreation(result.creationId(), team.id(), "sha", result,
                "applied", Instant.now(), Instant.now().plusSeconds(3600)));

        store.delete(team.id());

        assertThat(store.find(team.id())).isEmpty();
        assertThat(store.members(team.id())).isEmpty();
        assertThat(store.session(session)).isEmpty();
        assertThat(store.delegation("d-1")).isEmpty();
        assertThat(store.hire(new HireId("h-1"))).isEmpty();
        assertThat(store.denial(team.id(), "dev")).isEmpty();
        assertThat(store.creation(result.creationId())).isPresent();
    }

    @Test
    void creationIdempotencyAndPending() {
        Team team = team();
        store.save(team);
        TeamResult result = new TeamResult(team.id(), List.of(lead), List.of(), List.of(),
                new CreationId("creation-1"));
        TeamCreation creation = new TeamCreation(result.creationId(), team.id(), "sha", result,
                "pending", Instant.now(), Instant.now().plusSeconds(3600));
        store.saveCreation(creation);
        store.saveIdempotencyKey(creation.id(), new IdempotencyKey("key"));

        assertThat(store.creation(creation.id()).orElseThrow().status()).isEqualTo("pending");
        assertThat(store.creationByKey(project, new IdempotencyKey("key")).orElseThrow().id())
                .isEqualTo(creation.id());
        assertThat(store.pendingCreations()).hasSize(1);

        store.markCreation(creation.id(), "applied");
        assertThat(store.creation(creation.id()).orElseThrow().status()).isEqualTo("applied");
        assertThat(store.pendingCreations()).isEmpty();
    }

    @Test
    void sessionsAreArchivedNotDeleted() {
        Team team = team();
        store.save(team);
        SessionId session = SessionId.create();
        store.saveSession(new TeamSessionRow(session, team.id(), Instant.now(), Option.none()));
        assertThat(store.session(session).orElseThrow().teamId()).isEqualTo(team.id());
        store.archiveSessions(team.id(), Instant.now());
        assertThat(store.session(session).orElseThrow().archived()).isTrue();
    }

    @Test
    void delegationRoundTrip() {
        Team team = team();
        store.save(team);
        TeamDelegation delegation = new TeamDelegation("d-1", team.id(), lead, AgentId.create(),
                null, null, "do it", "running", "", 0, 0, "",
                Instant.now(), Instant.now());
        store.saveDelegation(delegation);
        assertThat(store.delegation("d-1").orElseThrow().task()).isEqualTo("do it");
        store.saveDelegation(new TeamDelegation("d-1", team.id(), lead, delegation.specialistAgentId(),
                null, SessionId.create(), "do it", "done", "ok", 1, 2, "",
                delegation.createdAt(), Instant.now()));
        assertThat(store.delegation("d-1").orElseThrow().status()).isEqualTo("done");
    }

    @Test
    void hiresAndDenials() {
        Team team = team();
        store.save(team);
        TeamHire hire = new TeamHire(new HireId("h-1"), team.id(), "owner", "new", "dev",
                "instructions", "auto", List.of("read"), Map.of("basis", "specialist"),
                "pending", null, Instant.now(), null, null);
        store.saveHire(hire);
        assertThat(store.hire(hire.id()).orElseThrow().name()).isEqualTo("new");
        assertThat(store.hires(team.id(), "pending")).hasSize(1);
        store.saveDenial(team.id(), "dev", "new", Instant.parse("2026-12-08T10:00:00Z"));
        assertThat(store.denial(team.id(), "dev")).isPresent();
        assertThat(store.denial(team.id(), "other")).isEmpty();
    }
}
