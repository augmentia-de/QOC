package de.augmentia.qoc.host;

import de.augmentia.oc.engine.core.model.*;
import de.augmentia.oc.engine.http.ConversationProjectionService;
import de.augmentia.oc.engine.http.Engine;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class ConversationProjectionRebuildTest {

    /** Own database: the drift scan sees only the sessions of this class. */
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "3");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "0");
    }

    @org.springframework.beans.factory.annotation.Autowired
    Engine engine;

    @Test
    void refusesRebuildWhenTheJournalDoesNotStartAtSessionCreation() {
        SessionId session = SessionId.create();
        var journal = engine.qocEngine().stores().journal();
        try {
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.SyntheticRaised(session, "orphan", Option.none(), Map.of())));

            ConversationProjectionService.Verification verification =
                    engine.verifyConversationProjection(session);

            assertThat(verification.journalComplete()).isFalse();
            assertThat(verification.consistent()).isFalse();
            assertThatThrownBy(() -> engine.rebuildConversationProjection(session))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("incomplete");
        } finally {
            journal.deleteAggregate(session.value());
        }
    }

    @Test
    void rebuildsUserAndAssistantMessagesFromTheJournal() {
        SessionId session = engine.createSession();
        var journal = engine.qocEngine().stores().journal();
        var conversation = engine.qocEngine().stores().conversation();
        try {
            InboxId inbox = InboxId.create();
            journal.append(new EventDraft(session.value(), 1, new SessionEvent.InboxEnqueued(
                    session, inbox, new InboxItem.UserItem("hello", List.of(), List.of(),
                    List.of(), Map.of()), Seq.of(1))));
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.InboxDelivered(session, inbox)));

            MessageId message = MessageId.create();
            AgentId agent = AgentId.create();
            ModelRef model = ModelRef.of(ProviderId.create(), ModelId.create());
            Instant now = Instant.now();
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.StepStarted(session, message, agent, model, now)));
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.TextEnded(session, message, "answer")));
            CallId call = CallId.create();
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.ToolCalled(session, message, call, ToolName.of("read"),
                            de.augmentia.oc.engine.core.json.JsonValue.ofNull(), true)));
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.ToolSucceeded(session, message, call,
                            List.of(new ToolContent.TextItem("ok")), Map.of(), true)));
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.StepEnded(session, message, FinishReason.NORMAL,
                            Money.zero(), TokenCount.zero())));

            ConversationProjectionService.Verification before =
                    engine.verifyConversationProjection(session);
            assertThat(before.consistent()).isFalse();
            assertThat(before.expectedMessages()).isEqualTo(2);
            assertThat(before.actualMessages()).isZero();
            assertThat(engine.scanProjectionDrift(500))
                    .extracting(Engine.ProjectionDrift::sessionId)
                    .contains(session.value());

            ConversationProjectionService.RebuildResult result =
                    engine.rebuildConversationProjection(session);

            assertThat(result.userMessages()).isEqualTo(1);
            assertThat(result.assistantMessages()).isEqualTo(1);
            List<Message> messages = conversation.messages(session, Seq.zero());
            assertThat(messages).hasSize(2);
            assertThat(messages.get(0)).isInstanceOf(Message.UserMessage.class);
            assertThat(((Message.UserMessage) messages.get(0)).text()).isEqualTo("hello");
            assertThat(messages.get(1)).isInstanceOf(Message.AssistantMessage.class);
            Message.AssistantMessage assistant = (Message.AssistantMessage) messages.get(1);
            assertThat(assistant.content()).hasSize(2);
            assertThat(assistant.content().get(1))
                    .isInstanceOf(de.augmentia.oc.engine.core.model.Content.ToolCardContent.class);

            ConversationProjectionService.Verification after =
                    engine.verifyConversationProjection(session);
            assertThat(after.consistent()).isTrue();
            assertThat(after.differences()).isEmpty();
            assertThat(engine.scanProjectionDrift(500))
                    .extracting(Engine.ProjectionDrift::sessionId)
                    .doesNotContain(session.value());
        } finally {
            conversation.deleteFrom(session, Seq.zero());
            engine.deleteSession(session);
            journal.deleteAggregate(session.value());
        }
    }
}
