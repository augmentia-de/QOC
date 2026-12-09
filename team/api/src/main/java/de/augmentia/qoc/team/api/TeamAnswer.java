package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;

import java.util.List;
import java.util.Map;

/** Answer of a team turn, with contributors and usage. */
public record TeamAnswer(
        String text,
        List<AgentId> contributors,
        long inputTokens,
        long outputTokens,
        Map<String, Object> meta
) {
    public TeamAnswer {
        if (text == null) text = "";
        contributors = contributors == null ? List.of() : List.copyOf(contributors);
        if (inputTokens < 0) inputTokens = 0;
        if (outputTokens < 0) outputTokens = 0;
        meta = meta == null ? Map.of() : Map.copyOf(meta);
    }
}
