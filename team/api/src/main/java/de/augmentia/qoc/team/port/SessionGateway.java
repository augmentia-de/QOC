package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;

/**
 * Host port for running an agent inside the engine.
 *
 * <p>Implementations resolve {@link AgentId} to the engine's agent name; the
 * engine itself works with names. Every call carries the principal explicitly
 * because workflow and recovery threads have no request scope.</p>
 */
public interface SessionGateway {

    SessionId createSession(AgentId agent, SessionOptions options, Principal principal);

    SessionResult run(AgentId agent, String prompt, SessionOptions options, Principal principal);

    SessionResult runChild(SessionId parent, AgentId child, String prompt,
                           SessionOptions options, Principal principal);

    /** Whether the principal owns the session (admins may access all). */
    boolean mayAccess(SessionId session, Principal principal);
}
