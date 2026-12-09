package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;

import java.util.List;

/** Decision about a hire proposal, with what was created. */
public record HireDecision(
        HireId hireId,
        boolean accepted,
        TeamId teamId,
        List<AgentId> createdAgentIds
) {
    public HireDecision {
        if (hireId == null) throw new IllegalArgumentException("hireId must not be null");
        createdAgentIds = createdAgentIds == null ? List.of() : List.copyOf(createdAgentIds);
    }
}
