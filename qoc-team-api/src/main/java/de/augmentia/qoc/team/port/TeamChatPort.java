package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;

/**
 * SPI the Quarkus extension implements: turns a prompt on a team session into a
 * team answer.
 *
 * <p>There is no silent fallback: a team session without a working port is an
 * explicit error, never an ordinary chat.</p>
 */
public interface TeamChatPort {

    boolean handles(SessionId session);

    /** Throws {@link de.augmentia.qoc.team.api.TeamError}, never returns empty. */
    TeamChatResult prompt(SessionId session, String text, Principal principal);
}
