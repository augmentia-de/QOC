package de.augmentia.qoc.team.domain;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;

import java.time.Instant;

/**
 * Persisted team aggregate root.
 *
 * <p>This is a store-level type, not part of the public API: the facade exposes
 * {@link de.augmentia.qoc.team.api.TeamView}. It is public because
 * {@link de.augmentia.qoc.team.store.TeamStore} returns it.</p>
 */
public record Team(
        TeamId id,
        ProjectId projectId,
        String name,
        String description,
        AgentId leadAgentId,
        TeamPolicy policy,
        String workspaceHint,
        Instant createdAt,
        Option<Instant> archivedAt
) {
    public Team {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        if (projectId == null) throw new IllegalArgumentException("projectId must not be null");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (leadAgentId == null) throw new IllegalArgumentException("leadAgentId must not be null");
        if (description == null) description = "";
        if (policy == null) policy = TeamPolicy.defaults();
        if (workspaceHint == null) workspaceHint = "";
        if (createdAt == null) createdAt = Instant.EPOCH;
        if (archivedAt == null) archivedAt = Option.none();
    }

    public boolean archived() {
        return archivedAt.isPresent();
    }
}
