package de.augmentia.qoc.teamspring;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Content;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Money;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.AssistantTime;
import de.augmentia.oc.engine.core.model.Location;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.core.port.store.SessionStore;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;

/**
 * Team {@link SessionGateway} on a Spring AI {@link ChatModel}.
 *
 * <p>Each agent run gets a durable QOC session (owner = principal), the prompt
 * and the answer are recorded in the conversation projection, and the model
 * call goes through Spring AI. Agent identity is resolved by the supplied
 * system-prompt function, the Spring-side counterpart of the Quarkus
 * {@code AgentCatalogue}.</p>
 *
 * <p>{@code runChild} creates a child session id from the parent, so the
 * parent/child relation stays visible in the session store.</p>
 */
public final class ChatModelSessionGateway implements SessionGateway {

    private final SessionStore sessions;
    private final ConversationStore conversation;
    private final ChatModel chatModel;
    private final Function<AgentId, String> systemPrompts;
    private final ModelRef model;
    private final Clock clock;

    public ChatModelSessionGateway(SessionStore sessions, ConversationStore conversation,
            ChatModel chatModel, Function<AgentId, String> systemPrompts, ModelRef model, Clock clock) {
        if (sessions == null) throw new IllegalArgumentException("sessions must not be null");
        if (conversation == null) throw new IllegalArgumentException("conversation must not be null");
        if (chatModel == null) throw new IllegalArgumentException("chatModel must not be null");
        if (systemPrompts == null) throw new IllegalArgumentException("systemPrompts must not be null");
        if (model == null) throw new IllegalArgumentException("model must not be null");
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        this.sessions = sessions;
        this.conversation = conversation;
        this.chatModel = chatModel;
        this.systemPrompts = systemPrompts;
        this.model = model;
        this.clock = clock;
    }

    @Override
    public SessionId createSession(AgentId agent, SessionOptions options, Principal principal) {
        if (agent == null) throw new IllegalArgumentException("agent must not be null");
        Principal who = principal == null ? Principal.anonymous() : principal;
        SessionId id = SessionId.create();
        putSession(id, agent, who);
        return id;
    }

    @Override
    public SessionResult run(AgentId agent, String prompt, SessionOptions options, Principal principal) {
        SessionId session = createSession(agent, options, principal);
        return execute(session, agent, prompt);
    }

    @Override
    public SessionResult runChild(SessionId parent, AgentId child, String prompt,
            SessionOptions options, Principal principal) {
        if (parent == null) throw new IllegalArgumentException("parent must not be null");
        if (child == null) throw new IllegalArgumentException("child must not be null");
        Principal who = principal == null ? Principal.anonymous() : principal;
        SessionId session = SessionId.create(parent);
        putSession(session, child, who);
        return execute(session, child, prompt);
    }

    @Override
    public boolean mayAccess(SessionId session, Principal principal) {
        if (session == null) return false;
        Principal who = principal == null ? Principal.anonymous() : principal;
        return sessions.info(session)
                .map(info -> who.isAdmin() || who.id().equals(info.ownerId()))
                .orElse(false);
    }

    private SessionResult execute(SessionId session, AgentId agent, String prompt) {
        String text = prompt == null ? "" : prompt;
        conversation.insert(session, conversation.nextSeq(session),
                new Message.UserMessage(MessageId.create(), text, List.of(), List.of(agent),
                        List.of(), java.util.Map.of(), clock.now()));

        ChatResponse response = chatModel.call(new Prompt(List.of(
                new org.springframework.ai.chat.messages.SystemMessage(systemPrompts.apply(agent)),
                new org.springframework.ai.chat.messages.UserMessage(text))));
        String answer = response == null || response.getResult() == null
                ? "" : response.getResult().getOutput().getText();
        if (answer == null) answer = "";

        Usage usage = response == null || response.getMetadata() == null
                ? null : response.getMetadata().getUsage();
        long input = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        long output = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();

        Instant now = clock.now();
        conversation.insert(session, conversation.nextSeq(session),
                new Message.AssistantMessage(MessageId.create(), agent, model,
                        List.of(new Content.TextContent(answer, now)),
                        Option.some(FinishReason.NORMAL), Option.none(), Option.none(), Option.none(),
                        Money.zero(), TokenCount.of(input, output),
                        new AssistantTime(now, now)));
        return new SessionResult(answer, session, input, output);
    }

    private void putSession(SessionId id, AgentId agent, Principal principal) {
        Instant now = clock.now();
        ProjectId project = ProjectId.create();
        sessions.put(new SessionInfo(id, project,
                new Location(Path.of("workspace"), project, Option.none()), "", agent,
                Option.none(), List.of(), Money.zero(), TokenCount.zero(), now, now,
                Option.none(), Option.none(), 0, Option.none(), principal.id()));
    }
}
