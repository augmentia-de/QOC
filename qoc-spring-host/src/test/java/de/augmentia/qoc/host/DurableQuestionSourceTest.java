package de.augmentia.qoc.host;

import de.augmentia.oc.engine.adapter.sql.QuestionSql;
import de.augmentia.oc.engine.http.DurableQuestionSource;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DurableQuestionSourceTest extends SpringHttpTestSupport {

    @org.springframework.beans.factory.annotation.Autowired
    DurableQuestionSource source;

    @org.springframework.beans.factory.annotation.Autowired
    DataSource dataSource;

    @Test
    void pendingFallsBackToTheDurableRowWhenMemoryLostIt() throws Exception {
        // Live finding 2026-12-09: a Stage-6 gate existed as a pending durable
        // row, but GET /session/{id}/question returned "no question" because
        // the in-memory registration was gone. The pending lookup must fall
        // back to the database.
        String sessionId = SessionId.create().value();
        String questionId = "q-" + UUID.randomUUID();
        Instant now = Instant.now();
        try {
            QuestionSql.persistPending(dataSource, questionId, sessionId,
                    "[{\"header\":\"Gate\",\"question\":\"Continue?\",\"multiple\":false,"
                            + "\"options\":[{\"label\":\"yes\",\"description\":\"go on\"}]}]",
                    now, now.plusSeconds(120), "hash-" + UUID.randomUUID());

            SessionId session = SessionId.parse(sessionId);
            assertThat(source.pending(session).isEmpty()).isFalse();
            assertThat(source.pending(session).orElseThrow().id()).isEqualTo(questionId);
            assertThat(source.pending(session).orElseThrow().questions().get(0).question())
                    .isEqualTo("Continue?");
        } finally {
            source.cancel(SessionId.parse(sessionId));
            QuestionSql.deleteBySession(dataSource, sessionId);
        }
    }

    @Test
    void listPendingFallsBackToTheDurableRowWhenMemoryLostIt() throws Exception {
        // The chat UI polls GET /api/questions -> listPending(). A pending
        // durable row that is missing from the in-memory maps must still show
        // up in the questions panel.
        String sessionId = SessionId.create().value();
        String questionId = "q-" + UUID.randomUUID();
        Instant now = Instant.now();
        try {
            QuestionSql.persistPending(dataSource, questionId, sessionId,
                    "[{\"header\":\"Gate\",\"question\":\"Continue?\",\"multiple\":false,"
                            + "\"options\":[{\"label\":\"yes\",\"description\":\"go on\"}]}]",
                    now, now.plusSeconds(120), "hash-" + UUID.randomUUID());

            assertThat(source.listPending())
                    .anySatisfy(pending -> {
                        assertThat(pending.id()).isEqualTo(questionId);
                        assertThat(pending.session().value()).isEqualTo(sessionId);
                    });
        } finally {
            source.cancel(SessionId.parse(sessionId));
            QuestionSql.deleteBySession(dataSource, sessionId);
        }
    }

    @Test
    void rehydratesPendingQuestionAndRejectsSecondAnswer() throws Exception {
        String sessionId = SessionId.create().value();
        String questionId = "q-" + UUID.randomUUID();
        Instant now = Instant.now();
        try {
            QuestionSql.persistPending(dataSource, questionId, sessionId,
                    "[{\"header\":\"H\",\"question\":\"Continue?\",\"multiple\":false,"
                            + "\"options\":[{\"label\":\"yes\",\"description\":\"go on\"}]}]",
                    now, now.plusSeconds(120), "hash-" + UUID.randomUUID());

            source.rehydrate();

            assertThat(source.listPending())
                    .anySatisfy(pending -> {
                        assertThat(pending.id()).isEqualTo(questionId);
                        assertThat(pending.questions()).hasSize(1);
                        assertThat(pending.questions().get(0).question()).isEqualTo("Continue?");
                        assertThat(pending.questions().get(0).options()).hasSize(1);
                    });

            SessionId session = SessionId.parse(sessionId);
            assertThat(source.resolve(session, questionId, List.of("yes"), "first")).isTrue();
            assertThat(source.resolve(session, questionId, List.of("no"), "second")).isFalse();
        } finally {
            QuestionSql.deleteBySession(dataSource, sessionId);
        }
    }
}
