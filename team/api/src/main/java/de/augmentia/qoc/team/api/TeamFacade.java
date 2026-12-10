package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.port.AgentInfo;

import java.util.List;
import java.util.Optional;

/**
 * The only public API of the team module.
 *
 * <p>HTTP resources, workflow nodes and tools call this facade exclusively.
 * No client sends a ready-made execution plan: the facade plans and validates
 * every action itself.</p>
 */
public interface TeamFacade {

    // --- Provisioning -----------------------------------------------------

    /** Dry run: what would be created, with warnings and errors. Never executable. */
    TeamPreview preview(TeamSpec spec, Principal principal);

    /** Plans the specification again (server side) and creates everything. */
    TeamResult apply(TeamSpec spec, IdempotencyKey key, Principal principal);

    /** Takes a creation back inside the undo window. */
    UndoResult undo(CreationId creation, Principal principal);

    /**
     * Deletes a team the caller owns. With {@code deleteAgents} the member
     * agents are removed as well; agents the host refuses to remove stay in
     * the catalogue and are reported as kept.
     */
    TeamDeletion delete(TeamId team, boolean deleteAgents, Principal principal);

    /**
     * Updates one team member: its prompt and the requested tools. The host
     * clamps the tools to the caller's capabilities, so this never widens an
     * agent beyond its operator.
     */
    AgentInfo updateMember(TeamId team, de.augmentia.oc.engine.core.model.AgentId member,
                           String prompt, List<String> tools, Principal principal);

    // --- Reading ----------------------------------------------------------

    Optional<TeamView> find(TeamId id, Principal principal);

    List<TeamView> list(ProjectId project, Principal principal);

    /**
     * All teams the caller may see, across projects. Used by the chat UI to
     * offer team sessions without knowing the workspace project id.
     */
    List<TeamView> listAll(Principal principal);

    /**
     * One team pack by id, content only: agent slots, asks and texts.
     * Empty when the host does not carry the pack.
     */
    Optional<PackView> pack(String packId);

    /**
     * Pending hire proposals of a team the caller may see. The UI renders
     * them as the team owner's inbox; deciding happens via
     * {@link #decideHire}.
     */
    List<HireView> hires(TeamId team, Principal principal);

    /**
     * Catalogue agents the caller may use as team members for a project,
     * with their tools and the persistence flag. The UI renders the member
     * picker from this list; tools and permissions stay a host decision,
     * a team spec can never grant them.
     */
    List<AgentInfo> agents(ProjectId project, Principal principal);

    // --- Collaboration ----------------------------------------------------

    /** Advisory hint for the UI; not an execution permission. */
    CollaborationHint route(TeamId team, String prompt, Principal principal);

    /** Executes the hint; the facade re-checks speakers and limits. */
    TeamAnswer answer(TeamId team, String prompt, CollaborationHint hint, Principal principal);

    TeamAnswer answerDirect(TeamId team, String prompt, Principal principal);

    TeamAnswer discuss(TeamId team, String prompt, Principal principal);

    TeamAnswer delegate(TeamId team, String prompt, Principal principal);

    // --- Hiring -----------------------------------------------------------

    HireDecision proposeHire(TeamId team, HireProposal proposal, Principal principal);

    HireDecision decideHire(HireId hire, boolean accept, Principal principal);

    // --- Sessions ---------------------------------------------------------

    /** Opens a new team chat session and binds it to the team. */
    TeamSession openSession(TeamId team, Principal principal);

    /** Attaches an existing session to the team (ownership checked). */
    TeamSession attachSession(TeamId team, SessionId session, Principal principal);

    /** Team a session belongs to; empty for ordinary single chats. */
    Optional<TeamSession> sessionOf(SessionId session);
}
