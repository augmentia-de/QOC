package de.augmentia.oc.engine.runtime.execution;

import de.augmentia.oc.engine.adapter.memory.InMemoryConversationStore;
import de.augmentia.oc.engine.adapter.memory.RuntimeState;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.TokenCount;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TurnPersistenceTest {

    private final RuntimeState state = new RuntimeState();
    private final InMemoryConversationStore conversation = new InMemoryConversationStore(state);
    private final TurnPersistence persistence = new TurnPersistence(conversation, new SystemClock());

    @Test
    void textOfUsesDeltasAndFallsBackToTerminalText() {
        assertThat(TurnPersistence.textOf(List.of(
                new ModelEvent.TextDelta("b", "hello "),
                new ModelEvent.TextDelta("b", "world")))).isEqualTo("hello world");

        assertThat(TurnPersistence.textOf(List.of(
                new ModelEvent.TextEnded("b", "terminal")))).isEqualTo("terminal");
    }

    @Test
    void appendAssistantStoresOnlyTheGivenStepText() {
        SessionId session = SessionId.create();
        boolean stored = persistence.appendAssistant(session, AgentId.create(), ref(),
                "second step", List.of(), FinishReason.NORMAL, TokenCount.of(1, 2));

        assertThat(stored).isTrue();
        List<Message> messages = conversation.messages(session, Seq.zero());
        assertThat(messages).hasSize(1);
        Message.AssistantMessage assistant = (Message.AssistantMessage) messages.getFirst();
        assertThat(assistant.content()).hasSize(1);
        assertThat(assistant.content().getFirst().toString()).contains("second step");
    }

    @Test
    void appendAssistantUsesTheCallerMessageId() {
        SessionId session = SessionId.create();
        MessageId messageId = MessageId.create();

        assertThat(persistence.appendAssistant(session, messageId, AgentId.create(), ref(),
                "shared identity", List.of(), FinishReason.NORMAL, TokenCount.zero())).isTrue();

        Message.AssistantMessage assistant = (Message.AssistantMessage)
                conversation.messages(session, Seq.zero()).getFirst();
        assertThat(assistant.id()).isEqualTo(messageId);
    }

    @Test
    void appendUserStoresPrompt() {
        SessionId session = SessionId.create();
        assertThat(persistence.appendUser(session, "hello")).isTrue();
        assertThat(conversation.messages(session, Seq.zero())).hasSize(1);
    }

    @Test
    void appendSyntheticStoresFeedbackForTheNextModelCall() {
        SessionId session = SessionId.create();
        assertThat(persistence.appendSynthetic(session, "missing tool", "verify-on-stop")).isTrue();
        assertThat(conversation.messages(session, Seq.zero()).getFirst())
                .isInstanceOf(Message.SyntheticMessage.class);
    }

    private static ModelRef ref() {
        return new ModelRef(ProviderId.create(), ModelId.create());
    }
}
