package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;

import java.util.List;

/** Outcome of a successful provisioning. */
public record TeamResult(
        TeamId teamId,
        List<AgentId> createdAgentIds,
        List<String> createdSkillIds,
        List<String> createdRoutineIds,
        CreationId creationId
) {
    public TeamResult {
        if (teamId == null) throw new IllegalArgumentException("teamId must not be null");
        if (creationId == null) throw new IllegalArgumentException("creationId must not be null");
        createdAgentIds = createdAgentIds == null ? List.of() : List.copyOf(createdAgentIds);
        createdSkillIds = createdSkillIds == null ? List.of() : List.copyOf(createdSkillIds);
        createdRoutineIds = createdRoutineIds == null ? List.of() : List.copyOf(createdRoutineIds);
    }
}
