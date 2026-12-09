package de.augmentia.oc.engine.adapter.sql;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC persistence for {@code question_request}. Kept in the adapter layer so
 * the Quarkus wiring/services stay free of java.sql.
 */
public final class QuestionSql {

    /** One still-pending durable question, as stored in the database. */
    public record PendingQuestion(String id, String sessionId, String questionsJson,
                                  Instant createdAt, Instant deadlineAt) {
    }

    private QuestionSql() {
    }

    public static void persistPending(DataSource dataSource, String id, String sessionId,
                                      String questionsJson, Instant createdAt, Instant deadline,
                                      String tokenHash) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "insert into question_request " +
                             "(id, session_id, questions_json, created_at, deadline_at, token_hash, status) " +
                             "values (?, ?, ?, ?, ?, ?, 'pending')")) {
            statement.setString(1, id);
            statement.setString(2, sessionId);
            statement.setString(3, questionsJson);
            statement.setTimestamp(4, Timestamp.from(createdAt));
            statement.setTimestamp(5, Timestamp.from(deadline));
            statement.setString(6, tokenHash);
            statement.executeUpdate();
        }
    }

    public static String[] pollAnswer(DataSource dataSource, String id) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select answer_selected, answer_text from question_request " +
                             "where id = ? and status = 'answered'")) {
            statement.setString(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return new String[]{resultSet.getString("answer_selected"), resultSet.getString("answer_text")};
                }
            }
        }
        return null;
    }

    public static void markAnswered(DataSource dataSource, String id) throws SQLException {
        markStatus(dataSource, id, "answered");
    }

    public static void markExpired(DataSource dataSource, String id) throws SQLException {
        markStatus(dataSource, id, "expired");
    }

    /**
     * Atomically stores the first answer for a question. Returns the number of
     * updated rows: {@code 0} means the question was already answered, expired
     * or unknown, and the caller must not treat the reply as accepted.
     */
    public static int updateAnswer(DataSource dataSource, String id, String selected, String text) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "update question_request set answer_selected = ?, answer_text = ?, status = 'answered' " +
                             "where id = ? and status = 'pending' and deadline_at > ?")) {
            statement.setString(1, selected);
            statement.setString(2, text);
            statement.setString(3, id);
            statement.setTimestamp(4, Timestamp.from(Instant.now()));
            return statement.executeUpdate();
        }
    }

    /** All questions that are still open and not past their deadline. */
    public static List<PendingQuestion> findPending(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select id, session_id, questions_json, created_at, deadline_at " +
                             "from question_request where status = 'pending' and deadline_at > ? " +
                             "order by created_at asc")) {
            statement.setTimestamp(1, Timestamp.from(Instant.now()));
            try (ResultSet resultSet = statement.executeQuery()) {
                List<PendingQuestion> pending = new ArrayList<>();
                while (resultSet.next()) pending.add(readPending(resultSet));
                return List.copyOf(pending);
            }
        }
    }

    /** One open question by id, or {@code null} when it is answered/expired. */
    public static PendingQuestion findPendingById(DataSource dataSource, String id) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select id, session_id, questions_json, created_at, deadline_at " +
                             "from question_request where id = ? and status = 'pending' and deadline_at > ?")) {
            statement.setString(1, id);
            statement.setTimestamp(2, Timestamp.from(Instant.now()));
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? readPending(resultSet) : null;
            }
        }
    }

    /**
     * The newest open question of one session, or {@code null}. Used as a
     * durable fallback when the in-memory registration lost the pending
     * question (the row survives restarts and memory divergence).
     */
    public static PendingQuestion findPendingBySession(DataSource dataSource, String sessionId) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select id, session_id, questions_json, created_at, deadline_at " +
                             "from question_request where session_id = ? and status = 'pending' " +
                             "and deadline_at > ? order by created_at desc limit 1")) {
            statement.setString(1, sessionId);
            statement.setTimestamp(2, Timestamp.from(Instant.now()));
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? readPending(resultSet) : null;
            }
        }
    }

    private static PendingQuestion readPending(ResultSet resultSet) throws SQLException {
        return new PendingQuestion(
                resultSet.getString("id"),
                resultSet.getString("session_id"),
                resultSet.getString("questions_json"),
                instant(resultSet, "created_at"),
                instant(resultSet, "deadline_at"));
    }

    /**
     * PostgreSQL returns a timestamp; SQLite stores epoch millis. Accept both
     * so the same adapter works for every supported backend.
     */
    private static Instant instant(ResultSet resultSet, String column) throws SQLException {
        try {
            Timestamp timestamp = resultSet.getTimestamp(column);
            return timestamp == null ? null : timestamp.toInstant();
        } catch (SQLException e) {
            long value = resultSet.getLong(column);
            return resultSet.wasNull() ? null : Instant.ofEpochMilli(value);
        }
    }

    public static void deleteBySession(DataSource dataSource, String sessionId) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "delete from question_request where session_id = ?")) {
            statement.setString(1, sessionId);
            statement.executeUpdate();
        }
    }

    public static String findIdByToken(DataSource dataSource, String tokenHash) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select id from question_request where token_hash = ? and status = 'pending' " +
                             "and deadline_at > ?")) {
            statement.setString(1, tokenHash);
            statement.setTimestamp(2, Timestamp.from(Instant.now()));
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getString("id") : null;
            }
        }
    }

    /** Expires every pending question of a session (run termination). */
    public static int expirePendingForSession(DataSource dataSource, String sessionId) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "update question_request set status = 'expired' " +
                             "where session_id = ? and status = 'pending'")) {
            statement.setString(1, sessionId);
            return statement.executeUpdate();
        }
    }

    public static String sessionIdForQuestion(DataSource dataSource, String questionId) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select session_id from question_request where id = ?")) {
            statement.setString(1, questionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getString("session_id") : null;
            }
        }
    }

    private static void markStatus(DataSource dataSource, String id, String status) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "update question_request set status = ? where id = ?")) {
            statement.setString(1, status);
            statement.setString(2, id);
            statement.executeUpdate();
        }
    }
}
