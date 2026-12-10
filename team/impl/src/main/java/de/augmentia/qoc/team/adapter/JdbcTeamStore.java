package de.augmentia.qoc.team.adapter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import de.augmentia.qoc.team.store.TeamTx;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC adapter for {@link TeamStore}.
 *
 * <p>Inside {@link #inTransaction} all operations share one thread-bound
 * connection; outside a transaction every call opens and closes its own
 * connection. This is what makes the provisioning journal and the team rows
 * atomic while reads stay usable from request threads.</p>
 */
final class JdbcTeamStore implements TeamTx {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final DataSource dataSource;
    private final ThreadLocal<Connection> bound = new ThreadLocal<>();

    JdbcTeamStore(DataSource dataSource) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource must not be null");
        this.dataSource = dataSource;
    }

    @Override
    public <T> T inTransaction(TransactionWork<T> work) {
        if (work == null) throw new IllegalArgumentException("work must not be null");
        if (bound.get() != null) return work.run(this);
        try (Connection c = dataSource.getConnection()) {
            boolean previousAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            bound.set(c);
            try {
                T result = work.run(this);
                c.commit();
                return result;
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                bound.remove();
                c.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("database transaction failed", e);
        }
    }

    // ---------------------------------------------------------------------
    // teams
    // ---------------------------------------------------------------------

    @Override
    public Optional<Team> find(TeamId id) {
        return Optional.ofNullable(queryOne("select * from team where id = ?", id.value(), rs -> new Team(
                new TeamId(rs.getString("id")),
                ProjectId.parse(rs.getString("project_id")),
                rs.getString("name"),
                rs.getString("description"),
                AgentId.parse(rs.getString("lead_agent_id")),
                parsePolicy(rs.getString("policy_json")),
                rs.getString("workspace_hint"),
                instant(rs.getString("created_at")),
                optionalInstant(rs.getString("archived_at")))));
    }

    @Override
    public List<Team> list(ProjectId project) {
        String sql = project == null
                ? "select * from team order by created_at"
                : "select * from team where project_id = ? order by created_at";
        return queryMany(sql, project == null ? null : project.value(),
                rs -> new Team(
                        new TeamId(rs.getString("id")),
                        ProjectId.parse(rs.getString("project_id")),
                        rs.getString("name"),
                        rs.getString("description"),
                        AgentId.parse(rs.getString("lead_agent_id")),
                        parsePolicy(rs.getString("policy_json")),
                        rs.getString("workspace_hint"),
                        instant(rs.getString("created_at")),
                        optionalInstant(rs.getString("archived_at"))));
    }

    @Override
    public void save(Team team) {
        update("""
                insert into team (id, project_id, name, description, lead_agent_id, policy_json,
                                  workspace_hint, created_at, archived_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set
                    project_id = excluded.project_id,
                    name = excluded.name,
                    description = excluded.description,
                    lead_agent_id = excluded.lead_agent_id,
                    policy_json = excluded.policy_json,
                    workspace_hint = excluded.workspace_hint,
                    archived_at = excluded.archived_at
                """,
                team.id().value(), team.projectId().value(), team.name(), team.description(),
                team.leadAgentId().value(), policyJson(team.policy()), team.workspaceHint(),
                text(team.createdAt()), team.archivedAt().map(JdbcTeamStore::text).orElse(null));
    }

    @Override
    public void saveMember(TeamId team, AgentId agent, String role, boolean lead) {
        int position = memberCount(team.value());
        update("""
                insert into team_member (team_id, agent_id, role, position, is_lead)
                values (?, ?, ?, ?, ?)
                on conflict (team_id, agent_id) do update set
                    role = excluded.role, is_lead = excluded.is_lead
                """, team.value(), agent.value(), role == null ? "" : role, position, lead ? 1 : 0);
    }

    @Override
    public void archive(TeamId id, Instant at) {
        update("update team set archived_at = ? where id = ?", text(at), id.value());
    }

    @Override
    public void delete(TeamId id) {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        // Explicit deletes instead of relying on ON DELETE CASCADE: SQLite
        // connections do not always enforce foreign keys. team_creation stays
        // as the provisioning history.
        inTransaction(tx -> {
            update("delete from team_member where team_id = ?", id.value());
            update("delete from team_session where team_id = ?", id.value());
            update("delete from team_delegation where team_id = ?", id.value());
            update("delete from team_hire where team_id = ?", id.value());
            update("delete from team_policy_denial where team_id = ?", id.value());
            update("delete from team where id = ?", id.value());
            return null;
        });
    }

    @Override
    public java.util.List<de.augmentia.qoc.team.api.TeamMember> members(TeamId team) {
        return queryMany("select * from team_member where team_id = ? order by position", team.value(),
                rs -> new de.augmentia.qoc.team.api.TeamMember(
                        AgentId.parse(rs.getString("agent_id")),
                        rs.getString("role"),
                        rs.getInt("is_lead") != 0));
    }

    private int memberCount(String teamId) {
        Integer count = queryOne("select count(*) as n from team_member where team_id = ?", teamId,
                rs -> rs.getInt("n"));
        return count == null ? 0 : count;
    }

    // ---------------------------------------------------------------------
    // creations
    // ---------------------------------------------------------------------

    @Override
    public Optional<TeamCreation> creation(CreationId id) {
        return Optional.ofNullable(queryOne("select * from team_creation where id = ?", id.value(), this::creation));
    }

    @Override
    public Optional<TeamCreation> creationByKey(ProjectId project, IdempotencyKey key) {
        if (key == null) return Optional.empty();
        return Optional.ofNullable(queryOne(
                "select * from team_creation where project_id = ? and idempotency_key = ?",
                List.of(project.value(), key.value()), this::creation));
    }

    @Override
    public List<TeamCreation> pendingCreations() {
        return queryMany("select * from team_creation where status = 'pending' order by created_at",
                (String) null, this::creation);
    }

    @Override
    public void saveCreation(TeamCreation creation) {
        update("""
                insert into team_creation (id, project_id, idempotency_key, request_sha256, team_id,
                                           result_json, status, undo_until, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set
                    request_sha256 = excluded.request_sha256,
                    result_json = excluded.result_json,
                    status = excluded.status,
                    undo_until = excluded.undo_until
                """, creation.id().value(), projectOf(creation.teamId()), null,
                creation.requestSha256(), creation.teamId().value(),
                resultJson(creation.result()), creation.status(),
                text(creation.undoUntil()), text(creation.createdAt()));
    }

    @Override
    public void saveIdempotencyKey(CreationId creation, IdempotencyKey key) {
        if (creation == null || key == null) return;
        update("update team_creation set idempotency_key = ? where id = ?", key.value(), creation.value());
    }

    @Override
    public void markCreation(CreationId id, String status) {
        update("update team_creation set status = ? where id = ?", status, id.value());
    }

    private String projectOf(TeamId teamId) {
        String project = queryOne("select project_id from team where id = ?", teamId.value(),
                rs -> rs.getString("project_id"));
        return project == null ? "" : project;
    }

    private TeamCreation creation(ResultSet rs) throws SQLException {
        return new TeamCreation(
                new CreationId(rs.getString("id")),
                new TeamId(rs.getString("team_id")),
                rs.getString("request_sha256"),
                parseResult(rs.getString("result_json")),
                rs.getString("status"),
                instant(rs.getString("created_at")),
                instant(rs.getString("undo_until")));
    }

    // ---------------------------------------------------------------------
    // sessions
    // ---------------------------------------------------------------------

    @Override
    public Optional<TeamSessionRow> session(SessionId session) {
        return Optional.ofNullable(queryOne("select * from team_session where session_id = ?", session.value(), rs ->
                new TeamSessionRow(SessionId.parse(rs.getString("session_id")),
                        new TeamId(rs.getString("team_id")),
                        instant(rs.getString("created_at")),
                        optionalInstant(rs.getString("archived_at")))));
    }

    @Override
    public void saveSession(TeamSessionRow row) {
        update("""
                insert into team_session (session_id, team_id, created_at, archived_at)
                values (?, ?, ?, ?)
                on conflict (session_id) do update set
                    archived_at = excluded.archived_at
                """, row.sessionId().value(), row.teamId().value(), text(row.createdAt()),
                row.archivedAt().map(JdbcTeamStore::text).orElse(null));
    }

    @Override
    public void archiveSessions(TeamId team, Instant at) {
        update("update team_session set archived_at = ? where team_id = ? and archived_at is null",
                text(at), team.value());
    }

    // ---------------------------------------------------------------------
    // delegations
    // ---------------------------------------------------------------------

    @Override
    public Optional<TeamDelegation> delegation(String id) {
        return Optional.ofNullable(queryOne("select * from team_delegation where id = ?", id, rs -> new TeamDelegation(
                rs.getString("id"),
                new TeamId(rs.getString("team_id")),
                AgentId.parse(rs.getString("lead_agent_id")),
                AgentId.parse(rs.getString("specialist_agent_id")),
                optionalSession(rs.getString("parent_session_id")),
                optionalSession(rs.getString("child_session_id")),
                rs.getString("task"),
                rs.getString("status"),
                rs.getString("result_text"),
                rs.getLong("input_tokens"),
                rs.getLong("output_tokens"),
                rs.getString("error_code"),
                instant(rs.getString("created_at")),
                instant(rs.getString("updated_at")))));
    }

    @Override
    public void saveDelegation(TeamDelegation d) {
        update("""
                insert into team_delegation (id, team_id, lead_agent_id, specialist_agent_id,
                                             parent_session_id, child_session_id, task, status,
                                             result_text, input_tokens, output_tokens, error_code,
                                             created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set
                    child_session_id = excluded.child_session_id,
                    status = excluded.status,
                    result_text = excluded.result_text,
                    input_tokens = excluded.input_tokens,
                    output_tokens = excluded.output_tokens,
                    error_code = excluded.error_code,
                    updated_at = excluded.updated_at
                """, d.id(), d.teamId().value(), d.leadAgentId().value(), d.specialistAgentId().value(),
                sessionText(d.parentSessionId()), sessionText(d.childSessionId()), d.task(), d.status(),
                d.resultText(), d.inputTokens(), d.outputTokens(), d.errorCode(),
                text(d.createdAt()), text(d.updatedAt()));
    }

    // ---------------------------------------------------------------------
    // hires
    // ---------------------------------------------------------------------

    @Override
    public Optional<TeamHire> hire(HireId id) {
        return Optional.ofNullable(queryOne("select * from team_hire where id = ?", id.value(), this::hire));
    }

    @Override
    public List<TeamHire> hires(TeamId team, String status) {
        String sql = status == null
                ? "select * from team_hire where team_id = ? order by created_at"
                : "select * from team_hire where team_id = ? and status = ? order by created_at";
        return status == null
                ? queryMany(sql, team.value(), this::hire)
                : queryMany(sql, List.of(team.value(), status), this::hire);
    }

    @Override
    public void saveHire(TeamHire h) {
        update("""
                insert into team_hire (id, team_id, proposed_by, name, role, instructions, model,
                                       tools_json, evidence_json, status, created_agent_id,
                                       created_at, decided_at, decided_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (id) do update set
                    status = excluded.status,
                    created_agent_id = excluded.created_agent_id,
                    decided_at = excluded.decided_at,
                    decided_by = excluded.decided_by
                """, h.id().value(), h.teamId().value(), h.proposedBy(), h.name(), h.role(),
                h.instructions(), h.model(), json(h.tools()), json(h.evidence()), h.status(),
                h.createdAgentId() == null ? null : h.createdAgentId().value(),
                text(h.createdAt()), h.decidedAt() == null ? null : text(h.decidedAt()), h.decidedBy());
    }

    private TeamHire hire(ResultSet rs) throws SQLException {
        String agent = rs.getString("created_agent_id");
        return new TeamHire(
                new HireId(rs.getString("id")),
                new TeamId(rs.getString("team_id")),
                rs.getString("proposed_by"),
                rs.getString("name"),
                rs.getString("role"),
                rs.getString("instructions"),
                rs.getString("model"),
                parseStrings(rs.getString("tools_json")),
                parseMap(rs.getString("evidence_json")),
                rs.getString("status"),
                agent == null || agent.isBlank() ? null : AgentId.parse(agent),
                instant(rs.getString("created_at")),
                rs.getString("decided_at") == null ? null : instant(rs.getString("decided_at")),
                rs.getString("decided_by"));
    }

    // ---------------------------------------------------------------------
    // denial memory
    // ---------------------------------------------------------------------

    @Override
    public Optional<Instant> denial(TeamId team, String roleKey) {
        String at = queryOne("select denied_at from team_policy_denial where team_id = ? and role_key = ?",
                List.of(team.value(), roleKey == null ? "" : roleKey), rs -> rs.getString("denied_at"));
        return at == null ? Optional.empty() : Optional.of(instant(at));
    }

    @Override
    public void saveDenial(TeamId team, String roleKey, String name, Instant at) {
        update("""
                insert into team_policy_denial (team_id, role_key, name, denied_at)
                values (?, ?, ?, ?)
                on conflict (team_id, role_key) do update set
                    name = excluded.name, denied_at = excluded.denied_at
                """, team.value(), roleKey == null ? "" : roleKey, name == null ? "" : name,
                text(at == null ? Instant.now() : at));
    }

    // ---------------------------------------------------------------------
    // plumbing
    // ---------------------------------------------------------------------

    private Connection connection() throws SQLException {
        Connection c = bound.get();
        return c != null ? c : dataSource.getConnection();
    }

    private interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private <T> T queryOne(String sql, String arg, RowMapper<T> mapper) {
        return queryOne(sql, arg == null ? List.<String>of() : List.of(arg), mapper);
    }

    private <T> T queryOne(String sql, List<String> args, RowMapper<T> mapper) {
        List<T> rows = queryMany(sql, args, mapper);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private <T> List<T> queryMany(String sql, String arg, RowMapper<T> mapper) {
        return queryMany(sql, arg == null ? List.<String>of() : List.of(arg), mapper);
    }

    private <T> List<T> queryMany(String sql, List<String> args, RowMapper<T> mapper) {
        Connection c = null;
        boolean own = false;
        try {
            c = connection();
            own = bound.get() == null;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                bind(ps, args == null ? List.of() : args);
                try (ResultSet rs = ps.executeQuery()) {
                    List<T> out = new ArrayList<>();
                    while (rs.next()) out.add(mapper.map(rs));
                    return out;
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("database read failed", e);
        } finally {
            close(c, own);
        }
    }

    private void update(String sql, Object... args) {
        Connection c = null;
        boolean own = false;
        try {
            c = connection();
            own = bound.get() == null;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                for (Object arg : args) ps.setObject(i++, arg);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            if (teamNameConflict(e)) {
                throw new TeamError.Conflict(
                        "a team with this name already exists in this project");
            }
            throw new IllegalStateException("database write failed", e);
        } finally {
            close(c, own);
        }
    }

    /**
     * The (project, lower(name)) index is the only unique constraint a team
     * save can violate; the check is a race backstop for callers that already
     * pre-checked the name.
     */
    private static boolean teamNameConflict(SQLException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String message = t.getMessage();
            if (message != null && message.contains("team_project_name")) return true;
        }
        return false;
    }

    private static void bind(PreparedStatement ps, List<String> args) throws SQLException {
        int i = 1;
        for (String arg : args) ps.setString(i++, arg);
    }

    private static void close(Connection c, boolean own) {
        if (own && c != null) {
            try {
                c.close();
            } catch (SQLException ignored) {
                // closing a borrowed connection must not mask the real error
            }
        }
    }

    private static String text(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static Instant instant(String raw) {
        return raw == null || raw.isBlank() ? Instant.EPOCH : Instant.parse(raw);
    }

    private static Option<Instant> optionalInstant(String raw) {
        return raw == null || raw.isBlank() ? Option.none() : Option.some(Instant.parse(raw));
    }

    private static String sessionText(SessionId id) {
        return id == null ? null : id.value();
    }

    private static SessionId optionalSession(String raw) {
        return raw == null || raw.isBlank() ? null : SessionId.parse(raw);
    }

    private static String policyJson(TeamPolicy policy) {
        try {
            return JSON.writeValueAsString(policy);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize team policy", e);
        }
    }

    private static TeamPolicy parsePolicy(String raw) {
        try {
            return raw == null || raw.isBlank() ? TeamPolicy.defaults() : JSON.readValue(raw, TeamPolicy.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot parse team policy", e);
        }
    }

    /** Result JSON is written field by field so engine ID types stay opaque. */
    private static String resultJson(TeamResult result) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("teamId", result.teamId().value());
        map.put("agentIds", result.createdAgentIds().stream().map(AgentId::value).toList());
        map.put("skillIds", result.createdSkillIds());
        map.put("routineIds", result.createdRoutineIds());
        map.put("creationId", result.creationId().value());
        try {
            return JSON.writeValueAsString(map);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize team result", e);
        }
    }

    private static TeamResult parseResult(String raw) {
        try {
            Map<String, Object> map = raw == null || raw.isBlank()
                    ? Map.of()
                    : JSON.readValue(raw, new TypeReference<Map<String, Object>>() {});
            List<AgentId> agents = new ArrayList<>();
            Object ids = map.get("agentIds");
            if (ids instanceof List<?> list) {
                for (Object id : list) agents.add(AgentId.parse(String.valueOf(id)));
            }
            return new TeamResult(
                    new TeamId(String.valueOf(map.getOrDefault("teamId", ""))),
                    agents,
                    strings(map.get("skillIds")),
                    strings(map.get("routineIds")),
                    new CreationId(String.valueOf(map.getOrDefault("creationId", ""))));
        } catch (com.fasterxml.jackson.core.JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalStateException("cannot parse team result", e);
        }
    }

    private static List<String> strings(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>();
        for (Object item : list) out.add(String.valueOf(item));
        return List.copyOf(out);
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value == null ? List.of() : value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize JSON column", e);
        }
    }

    private static List<String> parseStrings(String raw) {
        try {
            return raw == null || raw.isBlank() ? List.of()
                    : JSON.readValue(raw, new TypeReference<List<String>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot parse JSON column", e);
        }
    }

    private static Map<String, Object> parseMap(String raw) {
        try {
            return raw == null || raw.isBlank() ? Map.of()
                    : JSON.readValue(raw, new TypeReference<Map<String, Object>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("cannot parse JSON column", e);
        }
    }
}
