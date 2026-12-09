package de.augmentia.qoc.team.store;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.TeamId;

import java.time.Instant;

/**
 * Binding of one chat session to a team.
 *
 * <p>There is deliberately no foreign key to the engine session table: the team
 * module stays removable without touching the engine schema.</p>
 */
public record TeamSessionRow(SessionId sessionId, TeamId teamId, Instant createdAt,
                             Option<Instant> archivedAt) {
    public TeamSessionRow {
        if (sessionId == null) throw new IllegalArgumentException("sessionId must not be null");
        if (teamId == null) throw new IllegalArgumentException("teamId must not be null");
        if (createdAt == null) createdAt = Instant.EPOCH;
        if (archivedAt == null) archivedAt = Option.none();
    }

    public boolean archived() {
        return archivedAt.isPresent();
    }
}
