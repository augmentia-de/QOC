package de.augmentia.oc.engine.adapter.sql;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;

/** JDBC persistence for A2A task ownership. */
public final class A2ATaskOwnerSql {

    private A2ATaskOwnerSql() {
    }

    public static Optional<String> owner(DataSource dataSource, String taskId) throws SQLException {
        if (dataSource == null || taskId == null || taskId.isBlank()) return Optional.empty();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select owner_id from a2a_task_owner where task_id = ?")) {
            statement.setString(1, taskId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next()
                        ? Optional.ofNullable(resultSet.getString(1))
                        : Optional.empty();
            }
        }
    }

    /** Records the first owner only; concurrent create attempts are idempotent. */
    public static void record(DataSource dataSource, String taskId, String ownerId) throws SQLException {
        if (dataSource == null || taskId == null || taskId.isBlank()) return;
        String owner = ownerId == null || ownerId.isBlank() ? "anonymous" : ownerId;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "insert into a2a_task_owner (task_id, owner_id) values (?, ?) "
                             + "on conflict (task_id) do nothing")) {
            statement.setString(1, taskId);
            statement.setString(2, owner);
            statement.executeUpdate();
        }
    }

    public static int deleteCreatedBefore(DataSource dataSource, Instant cutoff) {
        if (dataSource == null || cutoff == null) return 0;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "delete from a2a_task_owner where created_at < ?")) {
            statement.setTimestamp(1, java.sql.Timestamp.from(cutoff));
            return statement.executeUpdate();
        } catch (SQLException e) {
            return 0;
        }
    }
}
