package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.QuestionSource;

import jakarta.enterprise.context.ApplicationScoped;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Human-in-the-loop questions for the web UI. {@link #ask} blocks until the UI
 * posts an answer or the timeout expires; a timeout returns an empty answer.
 *
 * <p>Questions are stored globally (not just per-session) so that pending
 * questions from background sessions are visible in the UI panel.</p>
 */
@ApplicationScoped
public class WebQuestionSource implements QuestionSource {

    private static final long TIMEOUT_SECONDS = 300;

    public record Pending(String id, SessionId session, String sessionTitle,
                          List<Question> questions, Instant createdAt, String url) {
        public Pending(String id, SessionId session, String sessionTitle,
                       List<Question> questions, Instant createdAt) {
            this(id, session, sessionTitle, questions, createdAt, "");
        }
    }

    private final Map<String, CompletableFuture<Answer>> futures = new ConcurrentHashMap<>();
    private final Map<String, Pending> pendingById = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToQuestionId = new ConcurrentHashMap<>();
    private final Map<String, Answer> answersById = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    @jakarta.inject.Inject
    EventBus eventBus;

    /**
     * Registers an externally created future so that the web UI / REST API can
     * resolve it. Returns the assigned question ID.
     */
    public String registerExternalFuture(CompletableFuture<Answer> future, SessionId session,
                                         List<Question> questions) {
        return registerExternalFuture(newQuestionId(), future, session, questions);
    }

    /**
     * Registers an externally created future under a caller-supplied ID.
     * Durable question sources use the database ID here so the email token,
     * the persisted row and the waiting future all share one identity.
     */
    public String registerExternalFuture(String id, CompletableFuture<Answer> future, SessionId session,
                                         List<Question> questions) {
        return registerExternalFuture(id, future, session, questions, "");
    }

    public String registerExternalFuture(String id, CompletableFuture<Answer> future, SessionId session,
                                         List<Question> questions, String url) {
        if (future == null || session == null || questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("future, session and questions must be set");
        }
        String effectiveId = id == null || id.isBlank() ? newQuestionId() : id.trim();
        futures.put(effectiveId, future);
        pendingById.put(effectiveId, new Pending(effectiveId, session, session.value(),
                List.copyOf(questions), Instant.now(), url == null ? "" : url));
        sessionToQuestionId.put(session.value(), effectiveId);
        publishPending(effectiveId, session);
        return effectiveId;
    }

    /** Opens a question without waiting for the web/mobile user. */
    @Override
    public de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> open(SessionId session, List<Question> questions) {
        if (session == null || questions == null || questions.isEmpty()) return de.augmentia.oc.engine.core.model.Option.none();
        String id = newQuestionId();
        CompletableFuture<Answer> future = new CompletableFuture<>();
        registerExternalFuture(id, future, session, questions);
        return de.augmentia.oc.engine.core.model.Option.some(new QuestionSource.QuestionHandle(id, ""));
    }

    public de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> open(String id, String url, SessionId session,
                                                      List<Question> questions) {
        if (id == null || id.isBlank() || session == null || questions == null || questions.isEmpty()) {
            return de.augmentia.oc.engine.core.model.Option.none();
        }
        CompletableFuture<Answer> future = new CompletableFuture<>();
        registerExternalFuture(id, future, session, questions, url);
        return de.augmentia.oc.engine.core.model.Option.some(new QuestionSource.QuestionHandle(id, url));
    }

    @Override
    public de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> active(SessionId session) {
        de.augmentia.oc.engine.core.model.Option<Pending> pending = pending(session);
        if (pending.isEmpty()) return de.augmentia.oc.engine.core.model.Option.none();
        Pending value = pending.orElseThrow();
        return de.augmentia.oc.engine.core.model.Option.some(new QuestionSource.QuestionHandle(value.id(), value.url()));
    }

    @Override
    public de.augmentia.oc.engine.core.model.Option<Answer> consumeAnswer(SessionId session, String questionId) {
        if (session == null || questionId == null) return de.augmentia.oc.engine.core.model.Option.none();
        Pending pending = pendingById.get(questionId);
        if (pending == null || !session.equals(pending.session())) return de.augmentia.oc.engine.core.model.Option.none();
        Answer answer = answersById.remove(questionId);
        cleanup(questionId);
        return de.augmentia.oc.engine.core.model.Option.of(answer);
    }

    /** Waits for an answer; used by the blocking legacy adapter only. */
    public Answer await(String questionId, long timeoutSeconds) {
        CompletableFuture<Answer> future = futures.get(questionId);
        if (future == null) return new Answer(List.of(), "");
        try {
            return future.get(Math.max(1, timeoutSeconds), TimeUnit.SECONDS);
        } catch (Exception e) {
            return new Answer(List.of(), "");
        }
    }

    private void publishPending(String id, SessionId session) {
        if (eventBus == null) return;
        try {
            String json = "{\"type\":\"question_pending\",\"id\":\"" + id
                    + "\",\"sessionId\":\"" + session.value() + "\"}";
            eventBus.publishLive("questions", json);
        } catch (RuntimeException e) {
            // A live-event failure must not lose the durable question.
        }
    }

    private String newQuestionId() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return "q_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Override
    public Answer ask(SessionId session, List<Question> questions) {
        if (session == null || questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("session and questions must be set");
        }
        de.augmentia.oc.engine.core.model.Option<QuestionSource.QuestionHandle> opened = open(session, questions);
        if (opened.isEmpty()) return new Answer(List.of(), "");
        String id = opened.orElseThrow().id();
        try {
            return await(id, TIMEOUT_SECONDS);
        } finally {
            cleanup(id);
        }
    }

    /** All currently pending, unanswered questions (across all sessions). */
    public List<Pending> listPending() {
        return pendingById.values().stream()
                .filter(pending -> !answersById.containsKey(pending.id()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    /** True while the question is open and has no answer yet. */
    public boolean isOpen(String questionId) {
        return questionId != null && pendingById.containsKey(questionId)
                && !answersById.containsKey(questionId);
    }

    /** The current pending question for a session, if any. */
    public de.augmentia.oc.engine.core.model.Option<Pending> pending(SessionId session) {
        if (session == null) return de.augmentia.oc.engine.core.model.Option.none();
        String id = sessionToQuestionId.get(session.value());
        if (id == null) return de.augmentia.oc.engine.core.model.Option.none();
        Pending pending = pendingById.get(id);
        return pending == null
                ? de.augmentia.oc.engine.core.model.Option.none()
                : de.augmentia.oc.engine.core.model.Option.of(pending);
    }

    /** Resolves a pending question by its ID. Returns true when it was still open. */
    public boolean resolve(String questionId, List<String> selected, String text) {
        if (questionId == null) return false;
        Pending pending = pendingById.get(questionId);
        if (pending == null) return false;
        Answer answer = new Answer(selected, text);
        // Single-use: the first answer wins. A second reply (double click,
        // retried mail, two browser tabs) must not trigger a second resume.
        if (answersById.putIfAbsent(questionId, answer) != null) return false;
        CompletableFuture<Answer> future = futures.get(questionId);
        if (future != null) future.complete(answer);
        // Publish SSE event for real-time UI update.
        if (eventBus != null) {
            try {
                String json = "{\"type\":\"question_resolved\",\"id\":\"" + questionId + "\"}";
                eventBus.publishLive("questions", json);
            } catch (Exception ignored) { }
        }
        return true;
    }

    /** Resolves a pending question for a session. Returns true when it was still open. */
    public boolean resolve(SessionId session, String questionId, List<String> selected, String text) {
        if (session == null || questionId == null) return false;
        Pending pending = pendingById.get(questionId);
        if (pending == null || !session.equals(pending.session())) return false;
        return resolve(questionId, selected, text);
    }

    /** Cleans up an externally registered future. */
    public void cleanupExternalFuture(String questionId) {
        cleanup(questionId);
    }

    private void cleanup(String questionId) {
        if (questionId == null) return;
        futures.remove(questionId);
        answersById.remove(questionId);
        Pending p = pendingById.remove(questionId);
        if (p != null) sessionToQuestionId.remove(p.session().value(), questionId);
    }

    /**
     * Cancels every pending question of a session and unblocks waiting prompt
     * threads with an empty answer. Used when a workflow run is terminated.
     *
     * @return number of cancelled questions
     */
    public int cancel(SessionId session) {
        if (session == null) return 0;
        int count = 0;
        for (Pending p : new ArrayList<>(pendingById.values())) {
            if (!session.value().equals(p.session().value())) continue;
            String id = p.id();
            CompletableFuture<Answer> future = futures.remove(id);
            pendingById.remove(id);
            sessionToQuestionId.remove(session.value(), id);
            if (future != null) {
                future.complete(new Answer(List.of(), ""));
                count++;
            }
            if (eventBus != null) {
                try {
                    eventBus.publishLive("questions",
                            "{\"type\":\"question_resolved\",\"id\":\"" + id + "\"}");
                } catch (Exception ignored) {
                }
            }
        }
        return count;
    }
}
