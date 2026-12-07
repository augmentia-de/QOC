package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.QuestionSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebQuestionSourceTest {

    @Test
    void durableStyleCallerSuppliedIdIsKept() {
        WebQuestionSource source = new WebQuestionSource();
        SessionId session = SessionId.create();
        CompletableFuture<QuestionSource.Answer> future = new CompletableFuture<>();

        String id = source.registerExternalFuture("q_email_token_id", future, session,
                List.of(new QuestionSource.Question("Q", "Continue?", List.of(), false)));

        assertTrue(source.resolve(session, id, List.of("yes"), ""));
        assertTrue(future.isDone());
    }

    @Test
    void openPausesAndConsumesTheAnswerWithoutWaiting() {
        WebQuestionSource source = new WebQuestionSource();
        SessionId session = SessionId.create();

        var handle = source.open(session,
                List.of(new QuestionSource.Question("Q", "Continue?", List.of(), false))).orElseThrow();
        assertTrue(handle.id().startsWith("q_"));
        assertTrue(source.active(session).isPresent());

        assertTrue(source.resolve(session, handle.id(), List.of("yes"), "go"));

        var answer = source.consumeAnswer(session, handle.id()).orElseThrow();
        assertTrue(answer.selected().contains("yes"));
        assertTrue(source.active(session).isEmpty());
    }

    @Test
    void questionCannotBeResolvedFromAnotherSession() {
        WebQuestionSource source = new WebQuestionSource();
        SessionId owner = SessionId.create();
        SessionId other = SessionId.create();
        CompletableFuture<QuestionSource.Answer> future = new CompletableFuture<>();
        String id = source.registerExternalFuture(future, owner,
                List.of(new QuestionSource.Question("Q", "Continue?", List.of(), false)));

        assertFalse(source.resolve(other, id, List.of("yes"), ""));
        assertFalse(future.isDone());

        assertTrue(source.resolve(owner, id, List.of("yes"), ""));
        assertTrue(future.isDone());
        assertTrue(source.listPending().isEmpty());
    }

    @Test
    void firstAnswerWinsAndSecondIsRejected() {
        WebQuestionSource source = new WebQuestionSource();
        SessionId session = SessionId.create();
        String id = source.open(session, List.of(new QuestionSource.Question(
                "header", "question", List.of(), false))).orElseThrow().id();

        assertTrue(source.resolve(id, List.of("a"), "first"));
        assertFalse(source.resolve(id, List.of("b"), "second"));
        assertFalse(source.isOpen(id));
        assertTrue(source.consumeAnswer(session, id).orElseThrow().selected()
                .contains("a"));
    }
}
