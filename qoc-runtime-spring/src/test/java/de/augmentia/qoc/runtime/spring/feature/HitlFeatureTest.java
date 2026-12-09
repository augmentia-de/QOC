package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.contract.PostgresSupport;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Durable HITL over the real question table. */
class HitlFeatureTest {

    private final RunIdentification runId = RunIdentification.random();

    private ExecutionContext context() {
        return ExecutionContext.root(runId, ExecutionPipeline.builder().build());
    }

    private final de.augmentia.oc.engine.testing.InMemoryJournal journal =
            new de.augmentia.oc.engine.testing.InMemoryJournal();

    private HitlFeature feature() {
        DurableQuestionRegistry registry = new DurableQuestionRegistry(PostgresSupport.dataSource(),
                new SystemClock());
        return new HitlFeature(registry, Duration.ofHours(1), journal);
    }

    @Test
    void interruptionPersistsAQuestionAndRestartSeesIt() {
        HitlFeature feature = feature();
        ExecutionContext interrupted = context();
        feature.onRunInterruption(new InteractionRequiredException(
                new PermissionGateFeature.ToolApprovalRequest("shell", "{}", "run?"),
                runId, "/tools/shell"), interrupted);

        String id = feature.openQuestion(runId).orElseThrow();
        assertThat(new DurableQuestionRegistry(PostgresSupport.dataSource(), new SystemClock())
                .pendingFor(QocRunSessions.of(runId)))
                .get()
                .extracting(de.augmentia.oc.engine.adapter.sql.QuestionSql.PendingQuestion::id)
                .isEqualTo(id);

        HitlFeature restarted = feature();
        ExecutionContext resumed = context();
        restarted.onRunStart(resumed);
        assertThat(resumed.getAttribute(HitlFeature.QUESTION_ID)).isEqualTo(id);

        assertThat(journal.history(QocRunSessions.of(runId).value(),
                de.augmentia.oc.engine.core.model.Seq.zero()))
                .extracting(de.augmentia.oc.engine.core.model.StoredEvent::type)
                .containsExactly("QuestionAsked");

        assertThat(restarted.answer(id, "once", "ok")).isTrue();
        assertThat(restarted.answer(id, "once", "second")).isFalse();
        assertThat(journal.history(QocRunSessions.of(runId).value(),
                de.augmentia.oc.engine.core.model.Seq.zero()))
                .extracting(de.augmentia.oc.engine.core.model.StoredEvent::type)
                .containsExactly("QuestionAsked", "QuestionAnswered");

        HitlFeature afterAnswer = feature();
        ExecutionContext next = context();
        afterAnswer.onRunStart(next);
        assertThat(next.getAttribute(HitlFeature.QUESTION_ID)).isNull();
    }

    @Test
    void finishingARunExpiresItsOpenQuestion() {
        HitlFeature feature = feature();
        ExecutionContext context = context();
        feature.onRunInterruption(new InteractionRequiredException("need input", runId, "/"), context);
        String id = feature.openQuestion(runId).orElseThrow();

        feature.onRunFailure(new org.springframework.ai.agent.RunException(runId,
                new IllegalStateException("boom")), context);

        assertThat(new DurableQuestionRegistry(PostgresSupport.dataSource(), new SystemClock())
                .pendingById(id)).isEmpty();
    }
}
