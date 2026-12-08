package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.core.error.StoreFailure;
import de.augmentia.oc.engine.core.event.ContractCodec;
import de.augmentia.oc.engine.core.event.EventCodec;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.Payload;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.StoredEvent;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.AtomicProjectionJournal;
import de.augmentia.oc.engine.core.port.store.Journal;
import de.augmentia.oc.engine.core.port.store.ProjectionWrite;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Shared JDBC event log with gapless sequences per aggregate (H9). */
public abstract class AbstractJdbcJournal implements Journal, AtomicProjectionJournal {

    private final DataSource dataSource;
    private final Clock clock;
    private final EventCodec codec;
    private final SqlDialect dialect;

    protected AbstractJdbcJournal(DataSource dataSource, Clock clock, EventCodec codec, SqlDialect dialect) {
        if (dataSource == null || clock == null || codec == null || dialect == null) {
            throw new IllegalArgumentException("journal dependencies must not be null");
        }
        this.dataSource = dataSource;
        this.clock = clock;
        this.codec = codec;
        this.dialect = dialect;
    }

    @Override
    public Seq append(EventDraft draft) {
        return dialect.transaction(dataSource, connection -> append(connection, draft));
    }

    @Override
    public List<Seq> appendAll(List<EventDraft> drafts) {
        if (drafts == null) throw new IllegalArgumentException("drafts must not be null");
        return dialect.transaction(dataSource, connection -> {
            List<Seq> sequences = new ArrayList<>(drafts.size());
            for (EventDraft draft : drafts) sequences.add(append(connection, draft));
            return List.copyOf(sequences);
        });
    }

    @Override
    public Seq appendAllWithProjection(List<EventDraft> drafts, ProjectionWrite projection) {
        if (drafts == null) throw new IllegalArgumentException("drafts must not be null");
        return dialect.transaction(dataSource, connection -> {
            Seq last = Seq.zero();
            for (EventDraft draft : drafts) last = append(connection, draft);
            if (projection != null) {
                projection.write((session, message) -> insertMessage(connection, session, message));
            }
            return last;
        });
    }

    private void insertMessage(Connection connection, SessionId session, Message message) {
        if (session == null || message == null) {
            throw new IllegalArgumentException("session and message must not be null");
        }
        long nextSeq;
        try (PreparedStatement statement = connection.prepareStatement(
                "select coalesce(max(seq), 0) + 1 from session_message where session_id = ?")) {
            statement.setString(1, session.value());
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                nextSeq = resultSet.getLong(1);
            }
        } catch (SQLException e) {
            throw new StoreFailure("cannot allocate conversation sequence", e);
        }
        String parent = null;
        try (PreparedStatement statement = connection.prepareStatement(
                "select id from session_message where session_id = ? order by seq desc limit 1")) {
            statement.setString(1, session.value());
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) parent = resultSet.getString(1);
            }
        } catch (SQLException e) {
            throw new StoreFailure("cannot read previous conversation message", e);
        }
        String json = Sql.json(ContractCodec.encode(message, Message.class));
        Sql.execute(connection,
                "insert into session_message " +
                        "(id, session_id, seq, type, data, parent_id, created_at) " +
                        "values (?, ?, ?, ?, " + dialect.jsonParameter() + ", ?, "
                        + dialect.nowExpression() + ")",
                message.id().value(), session.value(), nextSeq,
                message.getClass().getSimpleName(), json, parent);
    }

    @Override
    public Seq lastSeq(String aggregateId) {
        if (aggregateId == null || aggregateId.isBlank()) return Seq.zero();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "select seq from event_sequence where aggregate_id = ?")) {
            statement.setString(1, aggregateId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) return Seq.of(resultSet.getLong(1));
                return Seq.zero();
            }
        } catch (SQLException e) {
            throw new StoreFailure("cannot read event sequence", e);
        }
    }

    @Override
    public List<StoredEvent> history(String aggregateId, Seq after) {
        return query("select aggregate_id, seq, type, version, data, created_at from event " +
                "where aggregate_id = ? and seq > ? order by seq", aggregateId, after);
    }

    @Override
    public List<StoredEvent> historyOfType(String aggregateId, String type, Seq after) {
        return query("select aggregate_id, seq, type, version, data, created_at from event " +
                "where aggregate_id = ? and seq > ? and type = ? order by seq", aggregateId, after, type);
    }

    @Override
    public void deleteOlderThan(java.time.Instant cutoff) {
        if (cutoff == null) return;
        dialect.transaction(dataSource, connection -> {
            Sql.execute(connection, "delete from event where created_at < ?", java.sql.Timestamp.from(cutoff));
            return null;
        });
    }

    @Override
    public void deleteAggregate(String aggregateId) {
        if (aggregateId == null || aggregateId.isBlank()) {
            throw new IllegalArgumentException("aggregateId must not be blank");
        }
        dialect.transaction(dataSource, connection -> {
            Sql.execute(connection, "delete from event where aggregate_id = ?", aggregateId);
            Sql.execute(connection, "delete from event_sequence where aggregate_id = ?", aggregateId);
            return null;
        });
    }

    private Seq append(Connection connection, EventDraft draft) {
        long seq = nextSequence(connection, draft.aggregateId());
        String json = Sql.json(codec.encode(draft.payload()));
        Sql.execute(connection,
                "insert into event (aggregate_id, seq, type, version, data, created_at) " +
                        "values (?, ?, ?, ?, " + dialect.jsonParameter() + ", ?)",
                draft.aggregateId(), seq, draft.type(), draft.version(), json,
                java.sql.Timestamp.from(clock.now()));
        return Seq.of(seq);
    }

    private long nextSequence(Connection connection, String aggregateId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "insert into event_sequence (aggregate_id, seq) values (?, 1) " +
                        "on conflict (aggregate_id) do update set seq = event_sequence.seq + 1 " +
                        "returning seq")) {
            statement.setString(1, aggregateId);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getLong(1);
            }
        } catch (SQLException e) {
            throw new StoreFailure("cannot allocate event sequence", e);
        }
    }

    private List<StoredEvent> query(String sql, String aggregateId, Seq after, Object... extra) {
        Seq from = after == null ? Seq.zero() : after;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, aggregateId);
            statement.setLong(2, from.value());
            for (int i = 0; i < extra.length; i++) statement.setObject(3 + i, extra[i]);
            try (ResultSet resultSet = statement.executeQuery()) {
                List<StoredEvent> events = new ArrayList<>();
                while (resultSet.next()) {
                    String type = resultSet.getString("type");
                    int version = resultSet.getInt("version");
                    JsonValue data = Sql.parse(resultSet.getString("data"));
                    Result<Payload> payload = codec.decode(type, version, data);
                    if (payload instanceof Result.Err<Payload> error) {
                        // Degraded read: skip undecodable events instead of failing the whole history.
                        java.util.logging.Logger.getLogger(AbstractJdbcJournal.class.getName())
                                .warning("Skipping undecodable event " + type + " v" + version + ": " + error.error().message());
                        continue;
                    }
                    events.add(new StoredEvent(resultSet.getString("aggregate_id"),
                            Seq.of(resultSet.getLong("seq")), type, version,
                            payload.valueOrNull(), dialect.instant(resultSet, "created_at")));
                }
                return List.copyOf(events);
            }
        } catch (SQLException e) {
            throw new StoreFailure("cannot read event history", e);
        }
    }
}
