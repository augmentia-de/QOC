package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.QuestionSql;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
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
import java.util.ArrayList;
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

    /**
     * Re-registers durable pending questions after a restart. Without this the
     * DB row and the e-mail token survive, but the UI cannot show the question
     * and a reply cannot resolve the waiting run.
     */
    @org.springframework.context.event.EventListener(org.springframework.context.event.ContextRefreshedEvent.class)
    public void rehydrate() {
        DataSource dataSource = ds();
        if (dataSource == null) return;
        try {
            List<QuestionSql.PendingQuestion> pending = QuestionSql.findPending(dataSource);
            int restored = 0;
            for (QuestionSql.PendingQuestion row : pending) {
                if (webQuestionSource.isOpen(row.id())) continue;
                if (!register(row)) {
                    LOG.warning("cannot rehydrate question " + row.id());
                    continue;
                }
                restored++;
                startEmailPoller(row.id(), row.deadlineAt());
            }
            if (restored > 0) {
                LOG.info("rehydrated " + restored + " pending question(s)");
            }
        } catch (Exception e) {
            LOG.warning("question rehydration failed: " + e.getMessage());
        }
    }

    /**
     * Lazily loads one durable question into the in-memory source. This covers
     * a reply that arrives before the startup observer ran, and questions that
     * were created by another instance.
     */
    private boolean ensurePendingLoaded(String questionId) {
        if (questionId == null || questionId.isBlank()) return false;
        if (webQuestionSource.isOpen(questionId)) return true;
        DataSource dataSource = ds();
        if (dataSource == null) return false;
        try {
            QuestionSql.PendingQuestion row = QuestionSql.findPendingById(dataSource, questionId);
            if (row == null) return false;
            if (!register(row)) return false;
            startEmailPoller(row.id(), row.deadlineAt());
            return true;
        } catch (Exception e) {
            LOG.warning("cannot load question " + questionId + ": " + e.getMessage());
            return false;
        }
    }

    private boolean register(QuestionSql.PendingQuestion row) {
        SessionId session;
        try {
            session = SessionId.parse(row.sessionId());
        } catch (IllegalArgumentException e) {
            LOG.warning("invalid session id on question " + row.id());
            return false;
        }
        List<Question> questions = parseQuestions(row.questionsJson());
        if (questions.isEmpty()) return false;
        webQuestionSource.registerExternalFuture(row.id(), new CompletableFuture<>(),
                session, questions);
        return true;
    }

    private List<Question> parseQuestions(String json) {
        if (json == null || json.isBlank()) return List.of();
        JsonValue parsed = Json.parse(json).valueOrNull();
        if (!(parsed instanceof JsonValue.Arr array)) return List.of();
        List<Question> questions = new ArrayList<>();
        for (JsonValue value : array.values()) {
            if (!(value instanceof JsonValue.Obj object)) continue;
            String header = stringValue(object, "header");
            String question = stringValue(object, "question");
            boolean multiple = booleanValue(object, "multiple");
            List<Option> options = new ArrayList<>();
            if (object.values().get("options") instanceof JsonValue.Arr optionArray) {
                for (JsonValue option : optionArray.values()) {
                    if (option instanceof JsonValue.Obj optionObject) {
                        options.add(new Option(stringValue(optionObject, "label"),
                                stringValue(optionObject, "description")));
                    }
                }
            }
            questions.add(new Question(header, question, options, multiple));
        }
        return List.copyOf(questions);
    }

    private static String stringValue(JsonValue.Obj object, String key) {
        return object.values().get(key) instanceof JsonValue.Str value ? value.value() : "";
    }

    private static boolean booleanValue(JsonValue.Obj object, String key) {
        return object.values().get(key) instanceof JsonValue.Bool value && value.value();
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
        // The UI polls this list; in-memory registrations can be lost (restart,
        // failed resume race). Load durable rows first so an open gate is
        // always visible and answerable from the chat panel.
        loadDurablePending();
        return webQuestionSource.listPending();
    }

    private void loadDurablePending() {
        DataSource dataSource = ds();
        if (dataSource == null) return;
        try {
            for (QuestionSql.PendingQuestion row : QuestionSql.findPending(dataSource)) {
                if (!webQuestionSource.isOpen(row.id())) {
                    register(row);
                }
            }
        } catch (Exception e) {
            LOG.warning("pending question scan failed: " + e.getMessage());
        }
    }

    /** Resolves a pending question (delegates to web source). */
    public boolean resolve(String questionId, java.util.List<String> selected, String text) {
        if (!ensurePendingLoaded(questionId)) return false;
        DataSource dataSource = ds();
        if (dataSource != null) {
            try {
                // Questions registered only in memory (tests, non-durable
                // callers) have no row; durable rows must still be pending.
                if (QuestionSql.sessionIdForQuestion(dataSource, questionId) != null
                        && QuestionSql.updateAnswer(dataSource, questionId,
                        String.join(",", selected), text == null ? "" : text) == 0) {
                    return false;
                }
            } catch (Exception e) {
                LOG.warning("update answer failed: " + e.getMessage());
                return false;
            }
        }
        return webQuestionSource.resolve(questionId, selected, text);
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
        de.augmentia.oc.engine.core.model.Option<WebQuestionSource.Pending> pending =
                webQuestionSource.pending(session);
        if (pending.isPresent() || session == null) return pending;
        // The in-memory registration can diverge from the durable row (e.g. a
        // resumed turn that lost its thread). Fall back to the database so the
        // UI still discovers the question; resolving it loads it on demand.
        DataSource dataSource = ds();
        if (dataSource == null) return pending;
        try {
            QuestionSql.PendingQuestion row = QuestionSql.findPendingBySession(dataSource, session.value());
            if (row != null && ensurePendingLoaded(row.id())) {
                return webQuestionSource.pending(session);
            }
        } catch (Exception e) {
            LOG.warning("pending question lookup failed for " + session.value() + ": " + e.getMessage());
        }
        return pending;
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
        if (session == null || questionId == null) return false;
        if (!ensurePendingLoaded(questionId)) return false;
        WebQuestionSource.Pending pending = webQuestionSource.pending(session).orElse(null);
        if (pending == null || !questionId.equals(pending.id())) return false;
        DataSource dataSource = ds();
        if (dataSource != null) {
            try {
                String durableSession = QuestionSql.sessionIdForQuestion(dataSource, questionId);
                if (durableSession != null) {
                    if (!session.value().equals(durableSession)) return false;
                    if (QuestionSql.updateAnswer(dataSource, questionId,
                            String.join(",", selected), text == null ? "" : text) == 0) {
                        return false;
                    }
                }
            } catch (Exception e) {
                LOG.warning("update answer failed: " + e.getMessage());
                return false;
            }
        }
        return webQuestionSource.resolve(session, questionId, selected, text);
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
            Question question = questions.get(i);
            if (i > 0) json.append(",");
            json.append("{\"header\":\"").append(escape(question.header()))
                    .append("\",\"question\":\"").append(escape(question.question()))
                    .append("\",\"multiple\":").append(question.multiple())
                    .append(",\"options\":[");
            List<Option> options = question.options();
            for (int j = 0; j < options.size(); j++) {
                if (j > 0) json.append(",");
                json.append("{\"label\":\"").append(escape(options.get(j).label()))
                        .append("\",\"description\":\"").append(escape(options.get(j).description()))
                        .append("\"}");
            }
            json.append("]}");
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
