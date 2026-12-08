package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.ProjectId;

import java.time.Instant;
import java.util.List;

/** Read view of a team. */
public record TeamView(
        TeamId id,
        ProjectId projectId,
        String name,
        String description,
        AgentId leadAgentId,
        List<TeamMember> members,
        TeamPolicy policy,
        Instant createdAt
) {
    public TeamView {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        if (projectId == null) throw new IllegalArgumentException("projectId must not be null");
        if (name == null) name = "";
        if (description == null) description = "";
        members = members == null ? List.of() : List.copyOf(members);
        if (policy == null) policy = TeamPolicy.defaults();
        if (createdAt == null) createdAt = Instant.EPOCH;
    }
}
