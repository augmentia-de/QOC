package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.adapter.sql.QuestionSql;
import de.augmentia.oc.engine.core.error.StoreFailure;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.runtime.Clock;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable question registry for HITL, on the QOC {@code question_request}
 * table ({@link QuestionSql}).
 *
 * <p>A question is identified by its id and a single-use token hash. Answers
 * are stored atomically: the first answer wins, a late one is rejected. The
 * table is the read model; the journal records {@code QUESTION_ASKED} and
 * {@code QUESTION_ANSWERED} as {@code QOC.*} events.</p>
 */
public final class DurableQuestionRegistry {

    private final DataSource dataSource;
    private final Clock clock;

    public DurableQuestionRegistry(DataSource dataSource, Clock clock) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource must not be null");
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        this.dataSource = dataSource;
        this.clock = clock;
    }

    /** Opens a pending question with a deadline. */
    public QuestionHandle open(SessionId session, String questionsJson, Duration ttl) {
        if (session == null) throw new IllegalArgumentException("session must not be null");
        if (questionsJson == null) questionsJson = "{}";
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        String id = "q_" + UUID.randomUUID();
        String token = UUID.randomUUID() + "-" + UUID.randomUUID();
        String tokenHash = sha256(token);
        Instant now = clock.now();
        Instant deadline = now.plus(ttl);
        try {
            QuestionSql.persistPending(dataSource, id, session.value(), questionsJson, now, deadline, tokenHash);
        } catch (SQLException e) {
            throw new StoreFailure("cannot persist question", e);
        }
        return new QuestionHandle(id, token, tokenHash, deadline);
    }

    /** The newest open question of a session, if any. */
    public Optional<QuestionSql.PendingQuestion> pendingFor(SessionId session) {
        if (session == null) return Optional.empty();
        try {
            return Optional.ofNullable(QuestionSql.findPendingBySession(dataSource, session.value()));
        } catch (SQLException e) {
            throw new StoreFailure("cannot read pending question", e);
        }
    }

    /** One open question by id. */
    public Optional<QuestionSql.PendingQuestion> pendingById(String id) {
        try {
            return Optional.ofNullable(QuestionSql.findPendingById(dataSource, id));
        } catch (SQLException e) {
            throw new StoreFailure("cannot read pending question", e);
        }
    }

    /**
     * Stores an answer. Returns {@code false} when the question was already
     * answered or expired - the first answer wins.
     */
    public boolean answer(String id, String selected, String text) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        try {
            return QuestionSql.updateAnswer(dataSource, id, selected == null ? "" : selected,
                    text == null ? "" : text) > 0;
        } catch (SQLException e) {
            throw new StoreFailure("cannot answer question", e);
        }
    }

    /** The session a question belongs to. */
    public Optional<SessionId> sessionOf(String questionId) {
        if (questionId == null || questionId.isBlank()) return Optional.empty();
        try {
            String sessionId = QuestionSql.sessionIdForQuestion(dataSource, questionId);
            return sessionId == null ? Optional.empty() : Optional.of(SessionId.parse(sessionId));
        } catch (SQLException e) {
            throw new StoreFailure("cannot read question session", e);
        }
    }

    /** Expires every pending question of a session, e.g. when its run ends. */
    public int expirePending(SessionId session) {
        if (session == null) return 0;
        try {
            return QuestionSql.expirePendingForSession(dataSource, session.value());
        } catch (SQLException e) {
            throw new StoreFailure("cannot expire questions", e);
        }
    }

    /** Resolves a reply token to its open question id. */
    public Optional<String> findByToken(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        try {
            return Optional.ofNullable(QuestionSql.findIdByToken(dataSource, sha256(token)));
        } catch (SQLException e) {
            throw new StoreFailure("cannot resolve question token", e);
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Opaque handle of an opened question; {@code token} is shown once, only its hash is stored. */
    public record QuestionHandle(String id, String token, String tokenHash, Instant deadline) {
        public QuestionHandle {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
            if (token == null || token.isBlank()) throw new IllegalArgumentException("token must not be blank");
            if (tokenHash == null) throw new IllegalArgumentException("tokenHash must not be null");
            if (deadline == null) throw new IllegalArgumentException("deadline must not be null");
        }
    }
}
