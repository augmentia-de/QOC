package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.SessionId;

/** Result of one agent run. */
public record SessionResult(String text, SessionId sessionId, long inputTokens, long outputTokens) {
    public SessionResult {
        if (text == null) text = "";
        if (inputTokens < 0) inputTokens = 0;
        if (outputTokens < 0) outputTokens = 0;
    }
}
