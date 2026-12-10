package de.augmentia.qoc.team.store;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamDelegation;
import de.augmentia.qoc.team.domain.TeamHire;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for team state.
 *
 * <p>The database is the single source of truth. It returns domain types, so
 * it lives in {@code qoc-team/store}, not in the API module.</p>
 */
public interface TeamStore {

    // --- teams ------------------------------------------------------------

    Optional<Team> find(TeamId id);

    List<Team> list(ProjectId project);

    void save(Team team);

    void saveMember(TeamId team, AgentId agent, String role, boolean lead);

    java.util.List<de.augmentia.qoc.team.api.TeamMember> members(TeamId team);

    void archive(TeamId id, Instant at);

    /** Removes the team and its team-scoped rows; creations stay as history. */
    void delete(TeamId id);

    // --- creations (provisioning journal) ---------------------------------

    Optional<TeamCreation> creation(CreationId id);

    Optional<TeamCreation> creationByKey(ProjectId project, IdempotencyKey key);

    List<TeamCreation> pendingCreations();

    void saveCreation(TeamCreation creation);

    /**
     * Binds the client idempotency key to a creation. The key is not part of
     * {@link TeamCreation} because it is request metadata, but
     * {@link #creationByKey} must be able to find the row later.
     */
    void saveIdempotencyKey(CreationId creation, IdempotencyKey key);

    void markCreation(CreationId id, String status);

    // --- sessions ---------------------------------------------------------

    Optional<TeamSessionRow> session(SessionId session);

    void saveSession(TeamSessionRow row);

    void archiveSessions(TeamId team, Instant at);

    // --- delegations ------------------------------------------------------

    Optional<TeamDelegation> delegation(String id);

    void saveDelegation(TeamDelegation delegation);

    // --- hires ------------------------------------------------------------

    Optional<TeamHire> hire(HireId id);

    List<TeamHire> hires(TeamId team, String status);

    void saveHire(TeamHire hire);

    // --- denial memory ----------------------------------------------------

    /** When a hire with this role key was denied for the team. */
    Optional<Instant> denial(TeamId team, String roleKey);

    void saveDenial(TeamId team, String roleKey, String name, Instant at);

    // --- transactions -----------------------------------------------------

    <T> T inTransaction(TransactionWork<T> work);

    @FunctionalInterface
    interface TransactionWork<T> {
        T run(TeamTx tx);
    }
}
