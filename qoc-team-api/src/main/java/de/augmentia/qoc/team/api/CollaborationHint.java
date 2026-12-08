package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;

import java.util.List;

/**
 * Advisory routing hint. It names suggested speakers but grants no execution
 * permission: the facade re-checks every speaker against the caller's rights.
 */
public record CollaborationHint(Kind kind, List<AgentId> suggestedSpeakers, String reason) {
    public enum Kind { DIRECT, DISCUSS, DELEGATE }

    public CollaborationHint {
        if (kind == null) throw new IllegalArgumentException("kind must not be null");
        suggestedSpeakers = suggestedSpeakers == null ? List.of() : List.copyOf(suggestedSpeakers);
        if (reason == null) reason = "";
    }
}
