package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.QuestionSql;
import de.augmentia.oc.engine.core.model.SessionId;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
class DurableQuestionSourceTest {

    @Inject
    DurableQuestionSource source;

    @Inject
    DataSource dataSource;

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

            source.rehydrate(null);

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
