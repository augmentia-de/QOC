package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.contract.PostgresSupport;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class DurableQuestionRegistryTest {

    private DurableQuestionRegistry registry;
    private SessionId session;

    @BeforeEach
    void setUp() {
        registry = new DurableQuestionRegistry(PostgresSupport.dataSource(), new SystemClock());
        session = SessionId.create();
    }

    @Test
    void openQuestionIsPendingAndAnswerableOnce() {
        DurableQuestionRegistry.QuestionHandle handle =
                registry.open(session, "{\"q\":\"continue?\"}", Duration.ofMinutes(5));

        assertThat(registry.pendingFor(session)).get()
                .extracting(de.augmentia.oc.engine.adapter.sql.QuestionSql.PendingQuestion::id)
                .isEqualTo(handle.id());
        assertThat(registry.answer(handle.id(), "yes", "go")).isTrue();
        assertThat(registry.answer(handle.id(), "no", "late")).isFalse();
        assertThat(registry.pendingFor(session)).isEmpty();
    }

    @Test
    void tokenResolvesOnlyTheOpenQuestion() {
        DurableQuestionRegistry.QuestionHandle handle =
                registry.open(session, "{}", Duration.ofMinutes(5));

        assertThat(registry.findByToken(handle.token())).contains(handle.id());
        assertThat(registry.findByToken("unknown")).isEmpty();

        registry.answer(handle.id(), "yes", "");
        assertThat(registry.findByToken(handle.token())).isEmpty();
    }

    @Test
    void expiredQuestionIsNoLongerPending() {
        DurableQuestionRegistry.QuestionHandle handle =
                registry.open(session, "{}", Duration.ofMillis(1));
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertThat(registry.pendingById(handle.id())).isEmpty();
    }

    @Test
    void expirePendingClosesTheSessionQuestions() {
        registry.open(session, "{}", Duration.ofMinutes(5));
        assertThat(registry.expirePending(session)).isEqualTo(1);
        assertThat(registry.pendingFor(session)).isEmpty();
    }
}
