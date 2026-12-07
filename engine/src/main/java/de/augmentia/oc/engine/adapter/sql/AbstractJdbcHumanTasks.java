package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.core.error.StoreFailure;
import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.store.HumanTaskStore;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Shared JDBC implementation of {@link HumanTaskStore}. */
public abstract class AbstractJdbcHumanTasks implements HumanTaskStore {

    private final DataSource dataSource;
    private final SqlDialect dialect;

    protected AbstractJdbcHumanTasks(DataSource dataSource, SqlDialect dialect) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource must not be null");
        if (dialect == null) throw new IllegalArgumentException("dialect must not be null");
        this.dataSource = dataSource;
        this.dialect = dialect;
    }

    @Override
    public void upsert(HumanTask task) {
        if (task == null) throw new IllegalArgumentException("task must not be null");
        dialect.transaction(dataSource, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "insert into human_task " +
                            "(id, run_id, session_id, workflow_id, node_id, title, assignee, status, " +
                            " created_at, deadline_at, decision, feedback, channel, decided_at) " +
                            "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                            "on conflict (id) do update set " +
                            "run_id = excluded.run_id, session_id = excluded.session_id, " +
                            "workflow_id = excluded.workflow_id, node_id = excluded.node_id, " +
                            "title = excluded.title, assignee = excluded.assignee, status = excluded.status, " +
                            "created_at = excluded.created_at, deadline_at = excluded.deadline_at, " +
                            "decision = excluded.decision, feedback = excluded.feedback, " +
                            "channel = excluded.channel, decided_at = excluded.decided_at")) {
                statement.setString(1, task.id());
                statement.setString(2, task.runId());
                statement.setString(3, task.sessionId());
                statement.setString(4, task.workflowId());
                statement.setString(5, task.nodeId());
                statement.setString(6, task.title());
                statement.setString(7, task.assignee());
                statement.setString(8, task.status().name());
                dialect.setInstant(statement, 9, task.createdAt());
                dialect.setInstant(statement, 10, task.hasDeadline() ? task.deadline() : null);
                statement.setString(11, task.decision());
                statement.setString(12, task.feedback());
                statement.setString(13, task.channel());
                dialect.setInstant(statement, 14,
                        task.decidedAt() == null || Instant.EPOCH.equals(task.decidedAt()) ? null : task.decidedAt());
                statement.executeUpdate();
            } catch (SQLException e) {
                throw new StoreFailure("cannot upsert human task", e);
            }
            return null;
        });
    }

    @Override
    public void deleteBySession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        dialect.transaction(dataSource, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "delete from human_task where session_id = ?")) {
                statement.setString(1, sessionId);
                statement.executeUpdate();
            } catch (SQLException e) {
                throw new StoreFailure("cannot delete human tasks for session", e);
            }
            return null;
        });
    }

    @Override
    public Option<HumanTask> find(String id) {
        return readOne("select * from human_task where id = ?", id);
    }

    @Override
    public Option<HumanTask> findOpen(String runId, String nodeId) {
        return readOne("select * from human_task where run_id = ? and node_id = ? and status = 'OPEN' "
                + "order by created_at desc", runId == null ? "" : runId, nodeId == null ? "" : nodeId);
    }

    @Override
    public List<HumanTask> listOpen() {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select * from human_task where status = 'OPEN' order by created_at");
             ResultSet resultSet = statement.executeQuery()) {
            List<HumanTask> tasks = new ArrayList<>();
            while (resultSet.next()) tasks.add(map(resultSet));
            return List.copyOf(tasks);
        } catch (SQLException e) {
            throw new StoreFailure("cannot list human tasks", e);
        }
    }

    @Override
    public boolean decide(String id, String decision, String feedback, Instant at) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "update human_task set status = 'DECIDED', decision = ?, feedback = ?, decided_at = ? " +
                             "where id = ? and status = 'OPEN'")) {
            statement.setString(1, decision == null ? "" : decision);
            statement.setString(2, feedback == null ? "" : feedback);
            dialect.setInstant(statement, 3, at == null ? Instant.EPOCH : at);
            statement.setString(4, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StoreFailure("cannot decide human task", e);
        }
    }

    @Override
    public boolean expire(String id, Instant at) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "update human_task set status = 'EXPIRED', decision = 'expired', decided_at = ? " +
                             "where id = ? and status = 'OPEN'")) {
            dialect.setInstant(statement, 1, at == null ? Instant.EPOCH : at);
            statement.setString(2, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new StoreFailure("cannot expire human task", e);
        }
    }

    @Override
    public void cancelForRun(String runId) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "update human_task set status = 'CANCELLED', decision = 'cancelled', " +
                             "decided_at = created_at where run_id = ? and status = 'OPEN'")) {
            statement.setString(1, runId == null ? "" : runId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new StoreFailure("cannot cancel human tasks", e);
        }
    }

    @Override
    public int deleteResolvedBefore(Instant cutoff) {
        if (cutoff == null) return 0;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "delete from human_task where status <> 'OPEN' and decided_at < ?")) {
            dialect.setInstant(statement, 1, cutoff);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new StoreFailure("cannot purge human tasks", e);
        }
    }

    private Option<HumanTask> readOne(String sql, String... parameters) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setString(i + 1, parameters[i]);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Option.some(map(resultSet)) : Option.none();
            }
        } catch (SQLException e) {
            throw new StoreFailure("cannot read human task", e);
        }
    }

    private HumanTask map(ResultSet resultSet) throws SQLException {
        Instant deadline = dialect.instant(resultSet, "deadline_at");
        Instant decidedAt = dialect.instant(resultSet, "decided_at");
        return new HumanTask(
                resultSet.getString("id"),
                resultSet.getString("run_id"),
                resultSet.getString("session_id"),
                resultSet.getString("workflow_id"),
                resultSet.getString("node_id"),
                resultSet.getString("title"),
                resultSet.getString("assignee"),
                HumanTask.Status.valueOf(resultSet.getString("status")),
                dialect.instant(resultSet, "created_at"),
                deadline == null ? Instant.EPOCH : deadline,
                resultSet.getString("decision"),
                resultSet.getString("feedback"),
                resultSet.getString("channel"),
                decidedAt == null ? Instant.EPOCH : decidedAt);
    }
}
