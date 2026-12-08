package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;

/** One agent that belongs to a team. */
public record TeamMember(AgentId agentId, String role, boolean lead) {
    public TeamMember {
        if (agentId == null) throw new IllegalArgumentException("agentId must not be null");
        if (role == null) role = "";
    }
}
