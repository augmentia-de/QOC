package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.contract.PostgresSupport;
import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.StoredEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.SessionRepository;
import org.springframework.ai.session.jdbc.JdbcSessionRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The Spring journal on the real JDBC session repository (PostgreSQL). */
class QocSessionJournalJdbcPostgresTest {

    private QocSessionJournal journal;

    @BeforeEach
    void setUp() throws Exception {
        DataSource dataSource = PostgresSupport.dataSource();
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                    "org/springframework/ai/session/jdbc/schema-postgresql.sql"));
        }
        journal = journal(dataSource);
    }

    private static QocSessionJournal journal(DataSource dataSource) {
        SessionRepository repository = JdbcSessionRepository.builder().dataSource(dataSource).build();
        var sessions = DefaultSessionService.builder().sessionRepository(repository).build();
        return new QocSessionJournal(sessions, QocEventCodec.standard());
    }

    @Test
    void historySurvivesANewJournalInstance() {
        String aggregate = "jdbc-" + java.util.UUID.randomUUID();
        journal.append(new EventDraft(aggregate, 1, new SessionEvent.ExecutionStarted(SessionId.create())));
        journal.append(new EventDraft(aggregate, 1, new SessionEvent.InboxDelivered(
                SessionId.create(), de.augmentia.oc.engine.core.model.InboxId.create())));

        QocSessionJournal reopened = journal(PostgresSupport.dataSource());

        assertThat(reopened.lastSeq(aggregate)).isEqualTo(Seq.of(2));
        List<StoredEvent> history = reopened.history(aggregate, Seq.zero());
        assertThat(history).extracting(StoredEvent::seq).containsExactly(Seq.of(1), Seq.of(2));
        assertThat(history).extracting(StoredEvent::type)
                .containsExactly("ExecutionStarted", "InboxDelivered");
        assertThat(reopened.historyOfType(aggregate, "InboxDelivered", Seq.zero())).hasSize(1);
    }

    @Test
    void appendAllIsOneBatchAndKeepsTheSequence() {
        String aggregate = "jdbc-" + java.util.UUID.randomUUID();
        List<Seq> sequences = journal.appendAll(List.of(
                new EventDraft(aggregate, 1, new SessionEvent.ExecutionStarted(SessionId.create())),
                new EventDraft(aggregate, 1, new SessionEvent.ExecutionSucceeded(SessionId.create()))));

        assertThat(sequences).containsExactly(Seq.of(1), Seq.of(2));
        assertThat(journal.lastSeq(aggregate)).isEqualTo(Seq.of(2));
    }

    @Test
    void deleteAggregateRemovesTheSessionAndItsEvents() {
        String aggregate = "jdbc-" + java.util.UUID.randomUUID();
        journal.append(new EventDraft(aggregate, 1, new SessionEvent.ExecutionStarted(SessionId.create())));
        journal.deleteAggregate(aggregate);
        assertThat(journal.history(aggregate, Seq.zero())).isEmpty();
        assertThat(journal.lastSeq(aggregate)).isEqualTo(Seq.zero());
    }
}
