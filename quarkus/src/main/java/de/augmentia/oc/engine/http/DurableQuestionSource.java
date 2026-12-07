package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.QuestionSql;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.NotificationChannel;
import de.augmentia.oc.engine.core.port.human.QuestionSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import javax.sql.DataSource;

/**
 * Durable question source. Persists questions to the database, sends a
 * notification (email) with a single-use reply link, and polls the database
 * for an answer instead of holding an in-memory future indefinitely.
 *
 * <p>On timeout the question is marked as expired and an empty answer is
 * returned so the agent can continue or retry.</p>
 */
@ApplicationScoped
public class DurableQuestionSource implements QuestionSource {

    private static final Logger LOG = Logger.getLogger(DurableQuestionSource.class.getName());

    @Inject
    Instance<DataSource> dataSource;

    @Inject
    @ConfigProperty(name = "engine.storage", defaultValue = "")
    String storageKind;

    private DataSource ds() {
        if ("memory".equalsIgnoreCase(storageKind)) return null;
        return dataSource.isResolvable() ? dataSource.get() : null;
    }

    @Inject
    NotificationChannel notificationChannel;

    @Inject
    WebQuestionSource webQuestionSource;

    @Inject
    @ConfigProperty(name = "engine.question.timeout-seconds", defaultValue = "259200")
    long timeoutSeconds;

    @Inject
    @ConfigProperty(name = "engine.approval.base-url", defaultValue = "http://localhost:8090")
    String baseUrl;

    private final SecureRandom random = new SecureRandom();

    @Override
    public Answer ask(SessionId session, List<Question> questions) {
        if (session == null || questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("session and questions must be set");
        }
        de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> opened = open(session, questions);
        if (opened.isEmpty()) return new Answer(List.of(), "");
        String id = opened.orElseThrow().id();
        try {
            return webQuestionSource.await(id, effectiveTimeoutSeconds());
        } finally {
            consumeAnswer(session, id);
        }
    }

    @Override
    public de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> open(SessionId session, List<Question> questions) {
        if (session == null || questions == null || questions.isEmpty()) return de.augmentia.oc.engine.core.model.Option.none();
        if (ds() == null) return webQuestionSource.open(session, questions);
        String id = "q_" + java.util.UUID.randomUUID();
        long effectiveTimeout = effectiveTimeoutSeconds();
        Instant now = Instant.now();
        Instant deadline = now.plus(effectiveTimeout, ChronoUnit.SECONDS);
        String token = generateToken();
        String tokenHash = sha256(token);
        String url = baseUrl + "/api/question/" + token;

        try {
            persistPending(id, session.value(), questions, now, deadline, tokenHash);
        } catch (Exception e) {
            LOG.warning("question store unavailable: " + e.getMessage());
            return webQuestionSource.open(session, questions);
        }

        try {
            String qText = questions.stream().map(QuestionSource.Question::question)
                    .reduce((a, b) -> a + "\n" + b).orElse("");
            notificationChannel.sendQuestion(id, session, qText, url);
        } catch (RuntimeException e) {
            LOG.warning("notification failed: " + e.getMessage());
        }

        de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> handle =
                webQuestionSource.open(id, url, session, questions);
        if (handle.isPresent()) startEmailPoller(id, deadline);
        return handle;
    }

    private void startEmailPoller(String id, Instant deadline) {
        Thread.ofVirtual().name("email-poller-" + id).start(() -> {
            long deadlineMs = deadline.toEpochMilli();
            while (System.currentTimeMillis() < deadlineMs && webQuestionSource.isOpen(id)) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
                String[] answer = pollAnswer(id);
                if (answer != null) {
                    markAnswered(id);
                    List<String> selected = answer[0] == null || answer[0].isBlank()
                            ? List.of() : List.of(answer[0].split(","));
                    webQuestionSource.resolve(id, selected, answer[1] == null ? "" : answer[1]);
                    return;
                }
            }
            if (webQuestionSource.isOpen(id)) {
                markExpired(id);
                webQuestionSource.resolve(id, List.of(), "");
            }
        });
    }

    @Override
    public de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> active(SessionId session) {
        return webQuestionSource.active(session);
    }

    @Override
    public de.augmentia.oc.engine.core.model.Option<Answer> consumeAnswer(SessionId session, String questionId) {
        de.augmentia.oc.engine.core.model.Option<Answer> answer = webQuestionSource.consumeAnswer(session, questionId);
        if (answer.isPresent() && ds() != null) {
            Answer value = answer.orElseThrow();
            if (!value.selected().isEmpty() || !value.text().isBlank()) {
                try {
                    QuestionSql.updateAnswer(ds(), questionId,
                            String.join(",", value.selected()), value.text());
                } catch (Exception e) {
                    LOG.warning("update answer failed: " + e.getMessage());
                }
            }
        }
        return answer;
    }

    private long effectiveTimeoutSeconds() {
        return timeoutSeconds <= 0 ? 259200L : Math.min(timeoutSeconds, 259200L);
    }

    /** All currently pending questions (delegates to web source). */
    public java.util.List<WebQuestionSource.Pending> listPending() {
        return webQuestionSource.listPending();
    }

    /** Resolves a pending question (delegates to web source). */
    public boolean resolve(String questionId, java.util.List<String> selected, String text) {
        boolean resolved = webQuestionSource.resolve(questionId, selected, text);
        if (resolved && ds() != null) {
            try {
                QuestionSql.updateAnswer(ds(), questionId, String.join(",", selected),
                        text == null ? "" : text);
            } catch (Exception e) {
                LOG.warning("update answer failed: " + e.getMessage());
            }
        }
        return resolved;
    }

    /** Removes all durable question rows for a deleted session. */
    public void deleteBySession(String sessionId) {
        if (sessionId == null || sessionId.isBlank() || ds() == null) return;
        try {
            de.augmentia.oc.engine.adapter.sql.QuestionSql.deleteBySession(ds(), sessionId);
        } catch (Exception e) {
            LOG.warning("delete questions failed for " + sessionId + ": " + e.getMessage());
        }
    }

    /** The current pending question for a session, if any. */
    public de.augmentia.oc.engine.core.model.Option<WebQuestionSource.Pending> pending(SessionId session) {
        return webQuestionSource.pending(session);
    }

    /** Resolves a pending question by token (from email reply). */
    public boolean resolveByToken(String token, List<String> selected, String text) {
        String qid = findQuestionByToken(token);
        if (qid == null) return false;
        return resolve(qid, selected, text);
    }

    /** Resolves a pending question for a session. */
    public boolean resolve(de.augmentia.oc.engine.core.model.SessionId session, String questionId,
                          java.util.List<String> selected, String text) {
        boolean resolved = webQuestionSource.resolve(session, questionId, selected, text);
        if (resolved && ds() != null) {
            try {
                QuestionSql.updateAnswer(ds(), questionId, String.join(",", selected),
                        text == null ? "" : text);
            } catch (Exception e) {
                LOG.warning("update answer failed: " + e.getMessage());
            }
        }
        return resolved;
    }

    /**
     * Cancels pending questions for a terminated run: unblocks the in-memory
     * future and expires the durable row.
     *
     * @return number of in-memory questions that were still open
     */
    public int cancel(SessionId session) {
        if (session == null) return 0;
        int count = webQuestionSource.cancel(session);
        DataSource ds = ds();
        if (ds != null) {
            try {
                QuestionSql.expirePendingForSession(ds, session.value());
            } catch (Exception e) {
                LOG.warning("cancel pending questions failed: " + e.getMessage());
            }
        }
        return count;
    }

    private void persistPending(String id, String sessionId, List<Question> questions,
                                Instant now, Instant deadline, String tokenHash) throws Exception {
        // Serialize questions to JSON
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < questions.size(); i++) {
            if (i > 0) json.append(",");
            json.append("{\"header\":\"").append(escape(questions.get(i).header()))
                    .append("\",\"question\":\"").append(escape(questions.get(i).question()))
                    .append("\",\"multiple\":").append(questions.get(i).multiple()).append("}");
        }
        json.append("]");

        QuestionSql.persistPending(ds(), id, sessionId, json.toString(), now, deadline, tokenHash);
    }

    private String[] pollAnswer(String id) {
        try {
            return QuestionSql.pollAnswer(ds(), id);
        } catch (Exception e) {
            LOG.warning("poll failed: " + e.getMessage());
            return null;
        }
    }

    private void markAnswered(String id) {
        try {
            QuestionSql.markAnswered(ds(), id);
        } catch (Exception e) {
            LOG.warning("mark answered failed: " + e.getMessage());
        }
    }

    private void markExpired(String id) {
        try {
            QuestionSql.markExpired(ds(), id);
        } catch (Exception e) {
            LOG.warning("mark expired failed: " + e.getMessage());
        }
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Finds a pending question by its reply token. Returns the question ID or null. */
    public String findQuestionByToken(String token) {
        if (token == null || token.isBlank()) return null;
        if (ds() == null) return null;
        try {
            return QuestionSql.findIdByToken(ds(), sha256(token));
        } catch (Exception e) {
            LOG.warning("find by token failed: " + e.getMessage());
            return null;
        }
    }

    /** Gets the session ID for a question. */
    public String getSessionIdForQuestion(String questionId) {
        if (ds() == null) return null;
        try {
            return QuestionSql.sessionIdForQuestion(ds(), questionId);
        } catch (Exception e) {
            LOG.warning("get session failed: " + e.getMessage());
            return null;
        }
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return input;
        }
    }

    private String escape(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.toString();
    }
}
