package de.augmentia.qoc.teamspring;

import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.InboxEntry;
import de.augmentia.oc.engine.core.model.InboxId;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.core.port.store.SessionStore;
import de.augmentia.oc.engine.testing.InMemoryConversation;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChatModelSessionGatewayTest {

    private final TestSessionStore sessions = new TestSessionStore();
    private final TestConversationStore conversation = new TestConversationStore();
    private final AgentId agent = AgentId.create();
    private final ModelRef model = ModelRef.of(ProviderId.create(), ModelId.create());

    private ChatModelSessionGateway gateway(String answer) {
        return new ChatModelSessionGateway(sessions, conversation, new FixedChatModel(answer),
                requested -> "system prompt for " + requested.value(), model, new SystemClock());
    }

    @Test
    void runCreatesASessionRecordsTheConversationAndReturnsTheAnswer() {
        Principal principal = new Principal("alice", "Alice", List.of(), List.of(), Map.of(), null);
        SessionResult result = gateway("hello from the model")
                .run(agent, "hi", SessionOptions.of("team"), principal);

        assertThat(result.text()).isEqualTo("hello from the model");
        assertThat(result.inputTokens()).isEqualTo(7);
        assertThat(result.outputTokens()).isEqualTo(3);
        assertThat(sessions.info(result.sessionId()).orElseThrow().ownerId()).isEqualTo("alice");
        assertThat(conversation.messages(result.sessionId(), Seq.zero())).hasSize(2);
    }

    @Test
    void runChildLinksTheChildSessionToTheParent() {
        SessionId parent = gateway("a").run(agent, "hi", SessionOptions.of("team"), Principal.localAdmin())
                .sessionId();

        SessionResult child = gateway("b")
                .runChild(parent, agent, "child work", SessionOptions.of("team"), Principal.localAdmin());

        assertThat(child.sessionId().isChild()).isTrue();
        assertThat(child.sessionId().parent().orElseThrow()).isEqualTo(parent);
        assertThat(child.text()).isEqualTo("b");
    }

    @Test
    void accessFollowsOwnershipAndAdmin() {
        ChatModelSessionGateway gateway = gateway("a");
        SessionId session = gateway.run(agent, "hi", SessionOptions.of("team"),
                new Principal("alice", "Alice", List.of(), List.of(), Map.of(), null)).sessionId();

        assertThat(gateway.mayAccess(session,
                new Principal("alice", "Alice", List.of(), List.of(), Map.of(), null))).isTrue();
        assertThat(gateway.mayAccess(session,
                new Principal("bob", "Bob", List.of(), List.of(), Map.of(), null))).isFalse();
        assertThat(gateway.mayAccess(session, Principal.localAdmin())).isTrue();
    }

    private static final class FixedChatModel implements ChatModel {
        private final String answer;

        private FixedChatModel(String answer) {
            this.answer = answer;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return new ChatResponse(List.of(new Generation(new AssistantMessage(answer))),
                    ChatResponseMetadata.builder().usage(new DefaultUsage(7, 3)).build());
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }

        @Override
        public ChatOptions getOptions() {
            return ChatOptions.builder().build();
        }
    }

    /** Minimal write-capable session store for the test. */
    private static final class TestSessionStore implements SessionStore {
        private final Map<SessionId, SessionInfo> sessions = new LinkedHashMap<>();

        @Override
        public void put(SessionInfo info) {
            sessions.put(info.id(), info);
        }

        @Override
        public void setIdleOutcome(SessionId id, String outcome) {
        }

        @Override
        public void putInbox(InboxEntry entry) {
        }

        @Override
        public void removeInbox(SessionId session, InboxId id) {
        }

        @Override
        public List<SessionInfo> list() {
            return List.copyOf(sessions.values());
        }

        @Override
        public boolean delete(SessionId session) {
            return sessions.remove(session) != null;
        }

        @Override
        public Option<SessionInfo> info(SessionId session) {
            return Option.of(sessions.get(session));
        }

        @Override
        public List<InboxEntry> inbox(SessionId session) {
            return List.of();
        }

        @Override
        public Option<InboxEntry> inboxItem(SessionId session, InboxId id) {
            return Option.none();
        }
    }

    /** Conversation store over the engine's in-memory conversation. */
    private static final class TestConversationStore implements ConversationStore {
        private final InMemoryConversation delegate = new InMemoryConversation();

        @Override
        public void insertWithParent(SessionId session, Seq seq, Message message, Option<MessageId> parent) {
            delegate.addWithParent(session, seq, message, parent.orElse(null));
        }

        @Override
        public Seq nextSeq(SessionId session) {
            return Seq.of(delegate.size(session) + 1L);
        }

        @Override
        public Option<Seq> seqOf(SessionId session, MessageId message) {
            return Option.none();
        }

        @Override
        public void deleteFrom(SessionId session, Seq seq) {
        }

        @Override
        public List<Message> messages(SessionId session, Seq afterSeq) {
            return delegate.messages(session, afterSeq);
        }

        @Override
        public Option<Message> message(SessionId session, MessageId id) {
            return delegate.message(session, id);
        }

        @Override
        public Option<MessageId> parentOf(SessionId session, MessageId id) {
            return delegate.parentOf(session, id);
        }
    }
}
