package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * {@link SessionGateway} over {@link Engine}. The engine addresses agents by
 * name, so every call resolves the id through {@link AgentCatalogue} first and
 * passes the principal explicitly ({@code runPrompt} reads a request-scoped
 * principal when none is given, which workflow threads do not have).
 */
@ApplicationScoped
public class EngineSessionGateway implements SessionGateway {

    @Inject
    Engine engine;

    @Inject
    AgentCatalogue catalogue;

    @Override
    public SessionId createSession(AgentId agent, SessionOptions options, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        return engine.createSession(name(agent), who.id(), "workspace", false, who.roles());
    }

    @Override
    public SessionResult run(AgentId agent, String prompt, SessionOptions options, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        SessionId session = createSession(agent, options, who);
        Engine.PromptResult result = engine.runPrompt(session, prompt, null, Option.none(), who);
        return new SessionResult(result.text(), session, result.inputTokens(), result.outputTokens());
    }

    @Override
    public SessionResult runChild(SessionId parent, AgentId child, String prompt,
                                  SessionOptions options, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        de.augmentia.oc.engine.runtime.tool.subagent.SubagentRunner.SubagentResult result =
                engine.runSubagent(parent, name(child), prompt, 0, who);
        return new SessionResult(result.text(), result.childSession(),
                result.usage().input(), result.usage().output());
    }

    @Override
    public boolean mayAccess(SessionId session, Principal principal) {
        if (session == null) return false;
        Principal who = principal == null ? Principal.anonymous() : principal;
        return engine.session(session)
                .map(info -> who.isAdmin() || engine.isOwner(info, who.id()))
                .orElse(false);
    }

    private String name(AgentId agent) {
        if (agent == null) throw new IllegalArgumentException("agent must not be null");
        String name = catalogue.nameOf(agent);
        if (name == null) throw new IllegalArgumentException("unknown agent: " + agent.value());
        return name;
    }
}
