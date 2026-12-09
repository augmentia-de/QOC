package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.*;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.core.port.store.Journal;
import de.augmentia.oc.engine.core.port.store.SessionReader;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rebuilds and verifies the conversation read-model from the append-only
 * journal.
 *
 * <p>The journal is the source of truth for prompts, steps and tool outcomes.
 * A rebuild deletes the session's {@code session_message} rows and replays the
 * durable events into the same shapes
 * {@link de.augmentia.oc.engine.runtime.execution.TurnPersistence} writes during
 * a live turn.</p>
 */
public final class ConversationProjectionService {

    private final Journal journal;
    private final ConversationStore conversation;
    private final SessionReader sessions;

    public ConversationProjectionService(Journal journal, ConversationStore conversation,
                                         SessionReader sessions) {
        if (journal == null || conversation == null) {
            throw new IllegalArgumentException("journal and conversation must not be null");
        }
        this.journal = journal;
        this.conversation = conversation;
        this.sessions = sessions;
    }

    public RebuildResult rebuild(SessionId id) {
        if (id == null) throw new IllegalArgumentException("session id must not be null");
        List<StoredEvent> events = journal.history(id.value(), Seq.zero());
        if (!journalComplete(events)) {
            throw new IllegalStateException(
                    "journal history is incomplete; refusing to rebuild " + id.value());
        }
        conversation.deleteFrom(id, Seq.zero());
        List<Message> messages = new ArrayList<>();
        replay(id, events, messages::add);
        for (Message message : messages) {
            conversation.insert(id, conversation.nextSeq(id), message);
        }
        int users = 0;
        int assistants = 0;
        int synthetics = 0;
        for (Message message : messages) {
            if (message instanceof Message.UserMessage) users++;
            else if (message instanceof Message.AssistantMessage) assistants++;
            else if (message instanceof Message.SyntheticMessage) synthetics++;
        }
        return new RebuildResult(events.size(), users, assistants, synthetics);
    }

    /**
     * Compares the journal-derived message sequence with the stored
     * projection. A non-empty difference list means an admin should rebuild.
     */
    public Verification verify(SessionId id) {
        if (id == null) throw new IllegalArgumentException("session id must not be null");
        List<StoredEvent> events = journal.history(id.value(), Seq.zero());
        List<Message> actual = conversation.messages(id, Seq.zero());
        if (!journalComplete(events)) {
            return new Verification(false, 0, actual.size(),
                    List.of("journal history is incomplete; rebuild would be unsafe"));
        }
        List<Message> expected = new ArrayList<>();
        replay(id, events, expected::add);

        List<String> differences = new ArrayList<>();
        int max = Math.max(expected.size(), actual.size());
        for (int i = 0; i < max; i++) {
            if (i >= expected.size()) {
                differences.add("extra actual message at index " + i + " (" + type(actual.get(i)) + ")");
            } else if (i >= actual.size()) {
                differences.add("missing actual message at index " + i + " (" + type(expected.get(i)) + ")");
            } else if (!same(expected.get(i), actual.get(i))) {
                differences.add("message mismatch at index " + i
                        + " (expected " + type(expected.get(i))
                        + ", actual " + type(actual.get(i)) + ")");
            }
        }
        return new Verification(true, expected.size(), actual.size(), List.copyOf(differences));
    }

    private void replay(SessionId id, List<StoredEvent> events, MessageSink sink) {
        SessionInfo info = sessions == null ? null : sessions.info(id).orElse(null);
        AgentId fallbackAgent = info == null ? AgentId.create() : info.agent();
        ModelRef fallbackModel = info == null || info.model().isEmpty()
                ? ModelRef.of(ProviderId.create(), ModelId.create())
                : info.model().orElseThrow();

        Map<String, InboxItem> inbox = new LinkedHashMap<>();
        Map<String, StepBuilder> steps = new LinkedHashMap<>();

        for (StoredEvent stored : events) {
            if (!(stored.payload() instanceof SessionEvent event)) continue;
            if (event instanceof SessionEvent.InboxEnqueued enqueued) {
                inbox.put(enqueued.inboxId().value(), enqueued.item());
            } else if (event instanceof SessionEvent.InboxDelivered delivered) {
                InboxItem item = inbox.get(delivered.inboxId().value());
                if (item instanceof InboxItem.UserItem user) {
                    sink.accept(new Message.UserMessage(MessageId.create(), user.text(),
                            user.files(), user.agents(), user.skills(), user.metadata(),
                            stored.time()));
                } else if (item instanceof InboxItem.SyntheticItem synthetic) {
                    sink.accept(new Message.SyntheticMessage(MessageId.create(),
                            synthetic.text(), synthetic.description(), synthetic.metadata(),
                            stored.time()));
                }
            } else if (event instanceof SessionEvent.SyntheticRaised raised) {
                sink.accept(new Message.SyntheticMessage(MessageId.create(), raised.text(),
                        raised.description(), raised.metadata(), stored.time()));
            } else if (event instanceof SessionEvent.StepStarted started) {
                steps.put(started.assistantMessageId().value(),
                        new StepBuilder(started, stored.time()));
            } else if (event instanceof SessionEvent.TextEnded ended) {
                StepBuilder step = steps.get(ended.assistantMessageId().value());
                if (step != null) step.text = ended.text();
            } else if (event instanceof SessionEvent.ReasoningEnded ended) {
                StepBuilder step = steps.get(ended.assistantMessageId().value());
                if (step != null) step.reasoning = ended.text();
            } else if (event instanceof SessionEvent.ToolCalled called) {
                StepBuilder step = steps.get(called.assistantMessageId().value());
                if (step != null) {
                    step.tools.put(called.callId().value(), new ToolCard(called.callId(),
                            called.toolName(), called.input(),
                            new ToolState.Running(called.input(), Map.of()),
                            called.executed(), stored.time()));
                }
            } else if (event instanceof SessionEvent.ToolSucceeded succeeded) {
                StepBuilder step = steps.get(succeeded.assistantMessageId().value());
                if (step != null) {
                    ToolCard previous = step.tools.get(succeeded.callId().value());
                    if (previous != null) {
                        step.tools.put(succeeded.callId().value(), new ToolCard(
                                previous.id(), previous.name(), previous.input(),
                                new ToolState.Completed(previous.input(), succeeded.content(),
                                        succeeded.metadata()),
                                succeeded.executed(), previous.time()));
                    }
                }
            } else if (event instanceof SessionEvent.ToolFailed failed) {
                StepBuilder step = steps.get(failed.assistantMessageId().value());
                if (step != null) {
                    ToolCard previous = step.tools.get(failed.callId().value());
                    if (previous != null) {
                        step.tools.put(failed.callId().value(), new ToolCard(
                                previous.id(), previous.name(), previous.input(),
                                new ToolState.Failed(previous.input(), failed.error(),
                                        Option.none(), failed.metadata()),
                                failed.executed(), previous.time()));
                    }
                }
            } else if (event instanceof SessionEvent.StepEnded ended) {
                StepBuilder step = steps.remove(ended.assistantMessageId().value());
                if (step != null) {
                    emitAssistant(step, fallbackAgent, fallbackModel,
                            Option.some(ended.finish()), Option.none(),
                            ended.cost(), ended.tokens(), stored.time(), sink);
                }
            } else if (event instanceof SessionEvent.StepFailed failed) {
                StepBuilder step = steps.remove(failed.assistantMessageId().value());
                if (step != null) {
                    emitAssistant(step, fallbackAgent, fallbackModel,
                            Option.some(FinishReason.ABORTED), Option.some(failed.error()),
                            failed.cost(), failed.tokens(), stored.time(), sink);
                }
            }
        }
    }

    private void emitAssistant(StepBuilder step, AgentId fallbackAgent, ModelRef fallbackModel,
                               Option<FinishReason> finish, Option<SessionError> error,
                               Money cost, TokenCount tokens, Instant time, MessageSink sink) {
        List<Content> content = new ArrayList<>();
        if (!step.text.isBlank()) content.add(new Content.TextContent(step.text, step.started));
        if (!step.reasoning.isBlank()) {
            content.add(new Content.ReasoningContent(step.reasoning, step.started));
        }
        for (ToolCard card : step.tools.values()) {
            content.add(new Content.ToolCardContent(card));
        }
        if (content.isEmpty()) return;
        sink.accept(new Message.AssistantMessage(
                step.id,
                step.agent == null ? fallbackAgent : step.agent,
                step.model == null ? fallbackModel : step.model,
                content, finish, error, Option.none(), Option.none(),
                cost == null ? Money.zero() : cost,
                tokens == null ? TokenCount.zero() : tokens,
                AssistantTime.started(step.started).completed(time)));
    }

    /**
     * A rebuild is only safe when the journal starts at sequence one with the
     * session creation event. Retention or a partial import makes the replay
     * incomplete; deleting the projection then would lose real messages.
     */
    private static boolean journalComplete(List<StoredEvent> events) {
        return !events.isEmpty()
                && events.getFirst().seq().value() == 1
                && "SessionCreated".equals(events.getFirst().type());
    }

    private static boolean same(Message expected, Message actual) {
        if (expected == null || actual == null) return expected == actual;
        if (expected.getClass() != actual.getClass()) return false;
        if (expected instanceof Message.UserMessage left
                && actual instanceof Message.UserMessage right) {
            return left.text().equals(right.text());
        }
        if (expected instanceof Message.SyntheticMessage left
                && actual instanceof Message.SyntheticMessage right) {
            return left.text().equals(right.text());
        }
        if (expected instanceof Message.AssistantMessage left
                && actual instanceof Message.AssistantMessage right) {
            return left.id().equals(right.id()) && assistantText(left).equals(assistantText(right));
        }
        return expected.equals(actual);
    }

    private static String assistantText(Message.AssistantMessage message) {
        StringBuilder text = new StringBuilder();
        for (Content content : message.content()) {
            if (content instanceof Content.TextContent value) text.append(value.text());
        }
        return text.toString();
    }

    private static String type(Message message) {
        return message == null ? "null" : message.getClass().getSimpleName();
    }

    public record RebuildResult(int events, int userMessages, int assistantMessages,
                                int syntheticMessages) {
    }

    public record Verification(boolean journalComplete, int expectedMessages,
                               int actualMessages, List<String> differences) {
        public Verification {
            differences = differences == null ? List.of() : List.copyOf(differences);
        }

        public boolean consistent() {
            return journalComplete && differences.isEmpty();
        }

        public boolean canRebuild() {
            return journalComplete;
        }
    }

    @FunctionalInterface
    private interface MessageSink {
        void accept(Message message);
    }

    private static final class StepBuilder {
        private final MessageId id;
        private final AgentId agent;
        private final ModelRef model;
        private final Instant started;
        private String text = "";
        private String reasoning = "";
        private final Map<String, ToolCard> tools = new LinkedHashMap<>();

        private StepBuilder(SessionEvent.StepStarted started, Instant time) {
            this.id = started.assistantMessageId();
            this.agent = started.agent();
            this.model = started.model();
            this.started = time;
        }
    }
}
