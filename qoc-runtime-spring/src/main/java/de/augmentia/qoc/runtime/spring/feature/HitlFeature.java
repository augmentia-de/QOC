package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.adapter.sql.QuestionSql;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.store.Journal;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunHook;
import org.springframework.ai.agent.RunIdentification;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Durable HITL: an interrupted run persists its question, and a restarted run
 * sees the still-open question instead of silently continuing.
 *
 * <p>The {@code question_request} table is the read model; the journal keeps
 * {@code QUESTION_ASKED}/{@code QUESTION_ANSWERED} as {@code QOC.*} events.
 * Answers are single-use: the first answer wins.</p>
 *
 * <p>A run start never fails because of a pending question: it exposes the
 * question id as an attribute so the host can re-interrupt or wait for the
 * answer. This is what lets a second instance answer the question of a dead
 * first one.</p>
 */
public final class HitlFeature implements Feature, RunHook {

    /** Id of the open question of the current run, when one exists. */
    public static final AttributeKey<String> QUESTION_ID = AttributeKey.of("qoc.hitl.question-id", String.class);

    private final DurableQuestionRegistry questions;
    private final Duration ttl;
    private final Journal journal;
    private final Map<RunIdentification, String> opened = new ConcurrentHashMap<>();

    public HitlFeature(DurableQuestionRegistry questions, Duration ttl) {
        this(questions, ttl, null);
    }

    public HitlFeature(DurableQuestionRegistry questions, Duration ttl, Journal journal) {
        if (questions == null) throw new IllegalArgumentException("questions must not be null");
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        this.questions = questions;
        this.ttl = ttl;
        this.journal = journal;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installHook(this);
    }

    @Override
    public void onRunStart(ExecutionContext context) {
        SessionId session = QocRunSessions.of(context.getRunId());
        Optional<QuestionSql.PendingQuestion> pending = questions.pendingFor(session);
        if (pending.isPresent()) {
            opened.put(context.getRunId(), pending.get().id());
            context.setAttribute(QUESTION_ID, pending.get().id());
        }
    }

    @Override
    public void onRunInterruption(InteractionRequiredException interruption, ExecutionContext context) {
        SessionId session = QocRunSessions.of(context.getRunId());
        String json = questionsJson(interruption.getPayload());
        DurableQuestionRegistry.QuestionHandle handle = questions.open(session, json, ttl);
        opened.put(context.getRunId(), handle.id());
        if (journal != null) {
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.QuestionAsked(session, handle.id(), json, handle.deadline())));
        }
    }

    @Override
    public void onRunCompletion(Object output, ExecutionContext context) {
        finish(context.getRunId());
    }

    @Override
    public void onRunFailure(RunException error, ExecutionContext context) {
        finish(context.getRunId());
    }

    /** Answers the question. Returns {@code false} when it was already answered or expired. */
    public boolean answer(String questionId, String selected, String text) {
        boolean answered = questions.answer(questionId, selected, text);
        if (answered && journal != null) {
            questions.sessionOf(questionId).ifPresent(session -> journal.append(
                    new EventDraft(session.value(), 1, new SessionEvent.QuestionAnswered(session, questionId, true))));
        }
        return answered;
    }

    /** The open question id of a run, if any. */
    public Optional<String> openQuestion(RunIdentification runId) {
        return Optional.ofNullable(opened.get(runId));
    }

    private void finish(RunIdentification runId) {
        String id = opened.remove(runId);
        if (id != null) {
            questions.expirePending(QocRunSessions.of(runId));
        }
    }

    private static String questionsJson(Object payload) {
        Map<String, JsonValue> values = new LinkedHashMap<>();
        values.put("payload", JsonValue.of(String.valueOf(payload)));
        return Json.encode(new JsonValue.Obj(values));
    }
}
