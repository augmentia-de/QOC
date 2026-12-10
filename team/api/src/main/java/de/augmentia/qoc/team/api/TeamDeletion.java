package de.augmentia.qoc.team.api;

import java.util.List;

/**
 * Result of deleting a team.
 *
 * <p>The team row and its team-scoped rows are gone; agent ids removed with it
 * and agent ids the host kept (for example because the caller may not remove
 * them) are reported separately so the UI can tell the user what remains.</p>
 */
public record TeamDeletion(String teamId, List<String> deletedAgentIds, List<String> keptAgentIds) {

    public TeamDeletion {
        if (teamId == null || teamId.isBlank()) {
            throw new IllegalArgumentException("teamId must not be blank");
        }
        deletedAgentIds = deletedAgentIds == null ? List.of() : List.copyOf(deletedAgentIds);
        keptAgentIds = keptAgentIds == null ? List.of() : List.copyOf(keptAgentIds);
    }
}
