package de.augmentia.oc.engine.runtime.execution;

import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.AssistantTime;
import de.augmentia.oc.engine.core.model.Content;
import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Money;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.ToolCard;
import de.augmentia.oc.engine.core.model.ToolState;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.AtomicProjectionJournal;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.core.port.store.Journal;
import de.augmentia.oc.engine.core.port.store.ProjectionWrite;
import de.augmentia.oc.engine.runtime.step.StepResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Persists one turn's user and assistant projections.
 *
 * <p>The raw journal remains append-only; this class only owns the
 * conversation read-model writes and keeps the "best effort, but observable"
 * policy in one place. A failed insert is logged with session/turn context
 * instead of disappearing in a caller's empty catch block.</p>
 */
public final class TurnPersistence {

    private static final Logger LOG = Logger.getLogger(TurnPersistence.class.getName());

    private final ConversationStore conversation;
    private final Journal journal;
    private final Clock clock;

    public TurnPersistence(ConversationStore conversation, Clock clock) {
        this(conversation, null, clock);
    }

    public TurnPersistence(ConversationStore conversation, Journal journal, Clock clock) {
        if (conversation == null || clock == null) {
            throw new IllegalArgumentException("conversation and clock must not be null");
        }
        this.conversation = conversation;
        this.journal = journal;
        this.clock = clock;
    }

    /** Stores a synthetic status/feedback message so the next model call sees it. */
    public boolean appendSynthetic(SessionId session, String text, String description) {
        if (session == null) throw new IllegalArgumentException("session must not be null");
        String safeText = text == null ? "" : text;
        Option<String> safeDescription = Option.of(description);
        Message.SyntheticMessage message = new Message.SyntheticMessage(
                MessageId.create(), safeText, safeDescription, java.util.Map.of(), clock.now());
        EventDraft draft = new EventDraft(session.value(), 1,
                new SessionEvent.SyntheticRaised(session, safeText, safeDescription,
                        java.util.Map.of()));
        try {
            if (journal instanceof AtomicProjectionJournal atomic) {
                atomic.appendAllWithProjection(List.of(draft),
                        transaction -> transaction.insert(session, message));
            } else {
                if (journal != null) journal.append(draft);
                Seq seq = conversation.nextSeq(session);
                conversation.insert(session, seq, message);
            }
            return true;
        } catch (RuntimeException e) {
            LOG.warning("cannot store synthetic message for " + session.value() + ": " + e.getMessage());
            return false;
        }
    }

    /** Stores the user prompt. Returns false when the store rejected it. */
    public boolean appendUser(SessionId session, String prompt) {
        if (session == null) throw new IllegalArgumentException("session must not be null");
        try {
            Seq seq = conversation.nextSeq(session);
            conversation.insert(session, seq, new Message.UserMessage(
                    MessageId.create(), prompt == null ? "" : prompt,
                    List.of(), List.of(), List.of(), java.util.Map.of(), clock.now()));
            return true;
        } catch (RuntimeException e) {
            LOG.warning("cannot store user message for " + session.value() + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Stores one assistant step. Only the text of this step is persisted;
     * callers must pass the per-step text, not the accumulated answer.
     */
    public boolean appendAssistant(SessionId session, AgentId agent, ModelRef model,
                                   String stepText, List<StepResult.ToolCallOutcome> outcomes,
                                   FinishReason reason, TokenCount usage) {
        return appendAssistant(session, MessageId.create(), agent, model, stepText,
                outcomes, reason, usage);
    }

    /**
     * Writes the assistant projection under a caller-supplied message ID so
     * the journal step events and the conversation row share one identity.
     */
    public boolean appendAssistant(SessionId session, MessageId messageId, AgentId agent, ModelRef model,
                                   String stepText, List<StepResult.ToolCallOutcome> outcomes,
                                   FinishReason reason, TokenCount usage) {
        return appendAssistantWithEvents(session, messageId, agent, model, stepText,
                outcomes, reason, usage, List.of());
    }

    /**
     * Writes the assistant projection together with the journal step events.
     * When the journal supports {@link AtomicProjectionJournal}, both writes
     * use the same database transaction; otherwise the events are appended
     * first and the projection write remains best-effort/repairable.
     */
    public boolean appendAssistantWithEvents(SessionId session, MessageId messageId,
                                             AgentId agent, ModelRef model,
                                             String stepText,
                                             List<StepResult.ToolCallOutcome> outcomes,
                                             FinishReason reason, TokenCount usage,
                                             List<EventDraft> stepEvents) {
        if (session == null || messageId == null || agent == null || model == null) {
            throw new IllegalArgumentException("session, messageId, agent and model must not be null");
        }
        Message.AssistantMessage message = assistantMessage(messageId, agent, model,
                stepText, outcomes, reason, usage);
        if (message == null) return false;
        try {
            if (journal instanceof AtomicProjectionJournal atomic
                    && stepEvents != null && !stepEvents.isEmpty()) {
                ProjectionWrite projection = transaction -> transaction.insert(session, message);
                atomic.appendAllWithProjection(stepEvents, projection);
                return true;
            }
            if (journal != null && stepEvents != null && !stepEvents.isEmpty()) {
                journal.appendAll(stepEvents);
            }
            Seq seq = conversation.nextSeq(session);
            conversation.insert(session, seq, message);
            return true;
        } catch (RuntimeException e) {
            LOG.warning("cannot store assistant message for " + session.value() + ": " + e.getMessage());
            return false;
        }
    }

    private Message.AssistantMessage assistantMessage(MessageId messageId, AgentId agent,
                                                      ModelRef model, String stepText,
                                                      List<StepResult.ToolCallOutcome> outcomes,
                                                      FinishReason reason, TokenCount usage) {
        Instant now = clock.now();
        List<Content> content = new ArrayList<>();
        if (stepText != null && !stepText.isBlank()) {
            content.add(new Content.TextContent(stepText, now));
        }
        if (outcomes != null) {
            for (StepResult.ToolCallOutcome outcome : outcomes) {
                content.add(new Content.ToolCardContent(toCard(outcome, now)));
            }
        }
        if (content.isEmpty()) return null;
        return new Message.AssistantMessage(
                messageId, agent, model, content,
                Option.some(reason == null ? FinishReason.UNKNOWN : reason),
                Option.none(), Option.none(), Option.none(), Money.zero(),
                usage == null ? TokenCount.zero() : usage, AssistantTime.started(now));
    }

    /** Text deltas of one step, falling back to the terminal text event. */
    public static String textOf(List<ModelEvent> events) {
        if (events == null || events.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        for (ModelEvent event : events) {
            if (event instanceof ModelEvent.TextDelta delta) text.append(delta.text());
        }
        if (!text.isEmpty()) return text.toString();
        for (ModelEvent event : events) {
            if (event instanceof ModelEvent.TextEnded ended) return ended.text();
        }
        return "";
    }

    private static ToolCard toCard(StepResult.ToolCallOutcome outcome, Instant now) {
        ToolCall call = outcome.call();
        ToolState state = switch (outcome.outcome()) {
            case ToolOutcome.Ok ok -> new ToolState.Completed(
                    call.input(), ok.result().content(), ok.result().metadata());
            case ToolOutcome.Failed failed -> new ToolState.Failed(
                    call.input(), failed.error(), Option.none(), failed.metadata());
            default -> new ToolState.Completed(call.input(), List.of(), java.util.Map.of());
        };
        return new ToolCard(call.id(), call.name(), call.input(), state, true, now);
    }
}
