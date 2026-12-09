package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.SessionId;

/** Binding between a chat session and a team. */
public record TeamSession(TeamId teamId, SessionId sessionId) {
    public TeamSession {
        if (teamId == null) throw new IllegalArgumentException("teamId must not be null");
        if (sessionId == null) throw new IllegalArgumentException("sessionId must not be null");
    }
}
