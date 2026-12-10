package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Host port for the agent catalogue and agent store.
 *
 * <p>Every mutating method must enforce the caller's rights itself. A
 * {@link #create} clamps tools, permissions and roles against the caller; a
 * {@link #remove} refuses agents the caller may not touch.</p>
 */
public interface AgentDirectory {

    Optional<AgentInfo> find(AgentId id);

    List<AgentInfo> list(ProjectId project);

    boolean mayUse(AgentId id, Principal principal, ProjectId project);

    boolean mayCreateTeam(ProjectId project, Principal principal);

    boolean exists(ProjectId project, String name);

    /** Creates an agent; tools and rights are clamped to the caller's. */
    AgentId create(NewAgent agent, Principal principal);

    /**
     * Updates the prompt and the requested tools of an agent. The host clamps
     * the tools to the caller's capabilities and refuses agents the caller may
     * not touch. Returns {@code false} when the agent is unknown or refused.
     *
     * <p>The default refuses: a host that cannot edit agents stays fail-closed.</p>
     */
    default boolean update(AgentId id, String prompt, List<String> requestedTools,
                           Principal principal) {
        return false;
    }

    /** Removes an agent when the caller may do so. */
    boolean remove(AgentId id, Principal principal);

    /** Whether the agent did new work since {@code since} (undo then keeps it). */
    boolean hasNewWork(AgentId id, Instant since);
}
