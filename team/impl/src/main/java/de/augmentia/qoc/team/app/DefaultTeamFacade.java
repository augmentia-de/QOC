package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.HireDecision;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.HireView;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.PackView;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.api.TeamDeletion;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamPreview;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSession;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.api.TeamView;
import de.augmentia.qoc.team.api.UndoResult;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamHire;
import de.augmentia.qoc.team.domain.TeamPack;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.MessageDirectory;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;
import de.augmentia.qoc.team.port.TeamEventSink;
import de.augmentia.qoc.team.store.TeamStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Default implementation of {@link TeamFacade}. Package-private on purpose:
 * hosts use {@link TeamFacadeFactory}.
 */
final class DefaultTeamFacade implements TeamFacade {

    private final TeamStore store;
    private final AgentDirectory agents;
    private final SessionGateway sessions;
    private final MessageDirectory messages;
    private final TeamEventSink events;
    private final Clock clock;
    private final BooleanSupplier enabled;
    private final TeamProvisioner provisioner;
    private final TeamSessionService teamSessions;
    private final TeamRouter router;
    private final TeamDiscussion discussion;
    private final TeamDelegationService delegations;
    private final TeamHiringService hiring;
    private final TeamPolicy defaultPolicy;

    DefaultTeamFacade(TeamStore store, AgentDirectory agents, SessionGateway sessions,
                      MessageDirectory messages, TeamEventSink events, Clock clock,
                      BooleanSupplier enabled, TeamPolicy defaultPolicy,
                      TeamProvisioner provisioner, TeamRouter router, TeamDiscussion discussion,
                      TeamDelegationService delegations, TeamHiringService hiring) {
        this.store = store;
        this.agents = agents;
        this.sessions = sessions;
        this.messages = messages;
        this.events = events;
        this.clock = clock;
        this.enabled = enabled == null ? () -> true : enabled;
        this.provisioner = provisioner;
        this.teamSessions = new TeamSessionService(store, agents, sessions, clock);
        this.router = router;
        this.discussion = discussion;
        this.delegations = delegations;
        this.hiring = hiring;
        this.defaultPolicy = defaultPolicy == null ? TeamPolicy.defaults() : defaultPolicy;
    }

    // --- provisioning -----------------------------------------------------

    @Override
    public TeamPreview preview(TeamSpec spec, Principal principal) {
        requireEnabled();
        return provisioner.preview(withHostDefaults(spec),
                principal == null ? Principal.anonymous() : principal);
    }

    @Override
    public TeamResult apply(TeamSpec spec, IdempotencyKey key, Principal principal) {
        requireEnabled();
        Principal who = principal == null ? Principal.anonymous() : principal;
        TeamResult result = provisioner.apply(withHostDefaults(spec), key, who);
        emit("team.applied", Map.of("team", result.teamId().value(),
                "creation", result.creationId().value(), "principal", who.id()));
        return result;
    }

    @Override
    public AgentInfo updateMember(TeamId teamId, AgentId member, String prompt,
                                  List<String> tools, Principal principal) {
        requireEnabled();
        Principal who = principal == null ? Principal.anonymous() : principal;
        Team team = requireTeam(teamId, principal);
        boolean belongs = store.members(team.id()).stream()
                .anyMatch(entry -> entry.agentId().equals(member));
        if (!belongs) throw new TeamError.NotFound("team member");
        if (prompt == null) throw new TeamError.Invalid("prompt is required");
        if (!agents.update(member, prompt, tools, who)) {
            throw new TeamError.Forbidden("cannot edit this agent");
        }
        emit("team.member.updated", Map.of("team", team.id().value(),
                "agent", member.value(), "principal", who.id()));
        return agents.find(member).orElseThrow(() -> new TeamError.NotFound("team member"));
    }

    @Override
    public UndoResult undo(CreationId id, Principal principal) {        requireEnabled();
        Principal who = principal == null ? Principal.anonymous() : principal;
        TeamCreation creation = store.creation(id).orElseThrow(() -> new TeamError.NotFound("creation"));
        Team team = store.find(creation.teamId()).orElseThrow(() -> new TeamError.NotFound("team"));
        if (!agents.mayCreateTeam(team.projectId(), who)) {
            throw new TeamError.Forbidden("only a team owner may undo a creation");
        }
        if (!"applied".equals(creation.status())) {
            throw new TeamError.Conflict("this creation cannot be undone (" + creation.status() + ")");
        }
        if (clock.now().isAfter(creation.undoUntil())) {
            throw new TeamError.Conflict("the undo window has passed");
        }
        List<String> removed = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        for (AgentId agent : creation.result().createdAgentIds()) {
            if (agents.hasNewWork(agent, creation.createdAt())) {
                kept.add(agent.value());
            } else if (agents.remove(agent, who)) {
                removed.add(agent.value());
            } else {
                kept.add(agent.value());
            }
        }
        store.inTransaction(tx -> {
            tx.archiveSessions(creation.teamId(), clock.now());
            tx.archive(creation.teamId(), clock.now());
            tx.markCreation(id, "undone");
            return null;
        });
        emit("team.undone", Map.of("team", creation.teamId().value(),
                "creation", id.value(), "principal", who.id()));
        return new UndoResult(true, removed, kept);
    }

    @Override
    public TeamDeletion delete(TeamId id, boolean deleteAgents, Principal principal) {
        requireEnabled();
        Principal who = principal == null ? Principal.anonymous() : principal;
        Team team = requireTeam(id, principal);
        if (!agents.mayCreateTeam(team.projectId(), who)) {
            throw new TeamError.Forbidden("only a team owner may delete a team");
        }
        List<TeamMember> members = store.members(team.id());
        store.inTransaction(tx -> {
            tx.delete(team.id());
            return null;
        });
        List<String> removed = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        if (deleteAgents) {
            for (TeamMember member : members) {
                if (agents.remove(member.agentId(), who)) {
                    removed.add(member.agentId().value());
                } else {
                    kept.add(member.agentId().value());
                }
            }
        }
        emit("team.deleted", Map.of("team", team.id().value(),
                "agentsDeleted", removed.size(), "principal", who.id()));
        return new TeamDeletion(team.id().value(), removed, kept);
    }

    // --- reading ----------------------------------------------------------

    @Override
    public Optional<TeamView> find(TeamId id, Principal principal) {
        requireEnabled();
        Team team = store.find(id).orElse(null);
        if (team == null) return Optional.empty();
        if (!mayAccess(team, principal)) return Optional.empty();
        return Optional.of(view(team));
    }

    @Override
    public List<TeamView> list(ProjectId project, Principal principal) {
        requireEnabled();
        if (project == null) throw new TeamError.Invalid("project must not be null");
        return store.list(project).stream()
                .filter(team -> !team.archived())
                .filter(team -> mayAccess(team, principal))
                .map(this::view)
                .toList();
    }

    @Override
    public List<TeamView> listAll(Principal principal) {
        requireEnabled();
        return store.list(null).stream()
                .filter(team -> !team.archived())
                .filter(team -> mayAccess(team, principal))
                .map(this::view)
                .toList();
    }

    @Override
    public Optional<PackView> pack(String packId) {
        requireEnabled();
        if (packId == null || packId.isBlank()) return Optional.empty();
        return Optional.ofNullable(provisioner.pack(packId.trim()))
                .map(DefaultTeamFacade::packView);
    }

    @Override
    public List<HireView> hires(TeamId teamId, Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        return store.hires(team.id(), "pending").stream()
                .map(DefaultTeamFacade::hireView)
                .toList();
    }

    @Override
    public List<AgentInfo> agents(ProjectId project, Principal principal) {
        requireEnabled();
        if (project == null) throw new TeamError.Invalid("project must not be null");
        Principal who = principal == null ? Principal.anonymous() : principal;
        List<AgentInfo> out = new ArrayList<>();
        for (AgentInfo info : agents.list(project)) {
            if (agents.mayUse(info.id(), who, project)) out.add(info);
        }
        return List.copyOf(out);
    }

    // --- collaboration ----------------------------------------------------

    @Override
    public CollaborationHint route(TeamId teamId, String prompt, Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        return router.route(team, roster(team, principal), prompt, team.policy());
    }

    @Override
    public TeamAnswer answer(TeamId teamId, String prompt, CollaborationHint hint,
                             Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        CollaborationHint effective = hint == null ? route(teamId, prompt, principal) : hint;
        List<AgentInfo> roster = roster(team, principal);
        List<AgentId> speakers = checkedSpeakers(effective, roster);
        return switch (effective.kind()) {
            case DIRECT -> direct(team, prompt, speakers, principal);
            case DISCUSS -> discussion.discuss(team, prompt, speakers, principal, team.policy());
            case DELEGATE -> delegate(teamId, prompt, principal);
        };
    }

    @Override
    public TeamAnswer answerDirect(TeamId teamId, String prompt, Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        TeamPolicy direct = new TeamPolicy("direct", team.policy().hiringMode(),
                team.policy().autoHireCapPerDay(), team.policy().maxDiscussionTurns(),
                team.policy().maxTurnsPerAgent(), team.policy().maxDelegationsPerRequest());
        CollaborationHint hint = router.route(team, roster(team, principal), prompt, direct);
        return direct(team, prompt, checkedSpeakers(hint, roster(team, principal)), principal);
    }

    @Override
    public TeamAnswer discuss(TeamId teamId, String prompt, Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        List<AgentInfo> roster = roster(team, principal);
        CollaborationHint hint = router.route(team, roster, prompt, team.policy());
        List<AgentId> speakers = checkedSpeakers(hint, roster);
        if (hint.kind() == CollaborationHint.Kind.DIRECT) {
            return direct(team, prompt, speakers, principal);
        }
        return discussion.discuss(team, prompt, speakers, principal, team.policy());
    }

    @Override
    public TeamAnswer delegate(TeamId teamId, String prompt, Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        TeamAnswer answer = delegations.delegate(team, prompt, roster(team, principal), principal,
                team.policy());
        emit("team.delegated", Map.of("team", teamId.value(), "principal",
                principal == null ? "anonymous" : principal.id()));
        return answer;
    }

    // --- hiring -----------------------------------------------------------

    @Override
    public HireDecision proposeHire(TeamId teamId, HireProposal proposal, Principal principal) {
        requireEnabled();
        Team team = requireTeam(teamId, principal);
        if (!agents.mayCreateTeam(team.projectId(), principal)) {
            throw new TeamError.Forbidden("only a team owner may propose a hire");
        }
        HireDecision decision = hiring.propose(team, proposal, principal);
        emit("team.hire.proposed", Map.of("team", teamId.value(), "hire",
                decision.hireId().value(), "accepted", decision.accepted()));
        return decision;
    }

    @Override
    public HireDecision decideHire(HireId hire, boolean accept, Principal principal) {
        requireEnabled();
        HireDecision decision = hiring.decide(hire, accept, principal);
        emit("team.hire.decided", Map.of("team", decision.teamId().value(), "hire",
                hire.value(), "accepted", decision.accepted()));
        return decision;
    }

    // --- sessions ---------------------------------------------------------

    @Override
    public TeamSession openSession(TeamId team, Principal principal) {
        requireEnabled();
        TeamSession session = teamSessions.openSession(team, principal);
        emit("team.session.opened", Map.of("team", team.value(),
                "session", session.sessionId().value()));
        return session;
    }

    @Override
    public TeamSession attachSession(TeamId team, SessionId session, Principal principal) {
        requireEnabled();
        return teamSessions.attachSession(team, session, principal);
    }

    @Override
    public Optional<TeamSession> sessionOf(SessionId session) {
        return teamSessions.sessionOf(session);
    }

    // --- helpers ----------------------------------------------------------

    /** Applies the host's default policy when the request did not choose one. */
    private TeamSpec withHostDefaults(TeamSpec spec) {
        if (spec == null || !spec.policy().equals(TeamPolicy.defaults())) return spec;
        return new TeamSpec(spec.projectId(), spec.name(), spec.description(), spec.packId(),
                spec.members(), spec.names(), spec.answers(), defaultPolicy, spec.workspaceHint(),
                spec.overrides());
    }

    private void requireEnabled() {
        if (!enabled.getAsBoolean()) throw new TeamError.Disabled();
    }

    private boolean mayAccess(Team team, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        if (agents.mayUse(team.leadAgentId(), who, team.projectId())) return true;
        // Any usable member grants read access; collaboration still re-checks
        // every speaker in checkedSpeakers.
        for (TeamMember member : store.members(team.id())) {
            if (agents.mayUse(member.agentId(), who, team.projectId())) return true;
        }
        return false;
    }

    private Team requireTeam(TeamId id, Principal principal) {
        Team team = store.find(id).orElseThrow(() -> new TeamError.NotFound("team"));
        if (team.archived()) throw new TeamError.Conflict("team is archived");
        if (!mayAccess(team, principal)) throw new TeamError.Forbidden("not a team member");
        return team;
    }

    private List<AgentInfo> roster(Team team, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        List<AgentInfo> out = new ArrayList<>();
        for (AgentInfo info : agents.list(team.projectId())) {
            if (agents.mayUse(info.id(), who, team.projectId())) out.add(info);
        }
        if (out.stream().noneMatch(info -> info.id().equals(team.leadAgentId()))) {
            agents.find(team.leadAgentId()).ifPresent(out::add);
        }
        return List.copyOf(out);
    }

    private List<AgentId> checkedSpeakers(CollaborationHint hint, List<AgentInfo> roster) {
        List<AgentId> speakers = new ArrayList<>();
        for (AgentId speaker : hint.suggestedSpeakers()) {
            boolean allowed = roster.stream().anyMatch(info -> info.id().equals(speaker));
            if (!allowed) {
                throw new TeamError.Forbidden("speaker is not part of this team: " + speaker.value());
            }
            if (!speakers.contains(speaker)) speakers.add(speaker);
        }
        if (speakers.isEmpty() && !roster.isEmpty()) speakers.add(roster.get(0).id());
        if (speakers.isEmpty()) throw new TeamError.Invalid("team has no speakers");
        return List.copyOf(speakers);
    }

    private TeamAnswer direct(Team team, String prompt, List<AgentId> speakers, Principal principal) {
        AgentId speaker = speakers.isEmpty() ? team.leadAgentId() : speakers.get(0);
        SessionResult result = sessions.run(speaker, prompt,
                new SessionOptions("team-direct", "", 1), principal);
        return new TeamAnswer(result.text(), List.of(speaker), result.inputTokens(),
                result.outputTokens(), Map.of());
    }

    private TeamView view(Team team) {
        List<TeamMember> members = store.members(team.id());
        return new TeamView(team.id(), team.projectId(), team.name(), team.description(),
                team.leadAgentId(), members, team.policy(), team.createdAt());
    }

    /** Pack content projection for the UI: slots, asks and texts, never authority. */
    private static PackView packView(TeamPack pack) {
        List<PackView.SlotView> slots = pack.agents().stream()
                .map(slot -> new PackView.SlotView(slot.slot(), slot.lead(), slot.name(),
                        slot.role(), slot.model(), slot.persona()))
                .toList();
        List<PackView.AskView> asks = pack.asks().stream()
                .map(ask -> new PackView.AskView(ask.id(), ask.label(), ask.example()))
                .toList();
        return new PackView(pack.id(), pack.version(), pack.label(), pack.description(),
                pack.instructions(), pack.workspaceHint(), slots, asks, pack.firstPrompts(),
                pack.skills().size(), pack.routines().size());
    }

    /** Persisted hire projection; the created agent id stays empty until accepted. */
    private static HireView hireView(TeamHire hire) {
        return new HireView(hire.id().value(), hire.teamId().value(), hire.name(), hire.role(),
                hire.instructions(), hire.model(), hire.tools(), hire.evidence(), hire.status(),
                hire.proposedBy(), hire.createdAgentId() == null ? "" : hire.createdAgentId().value(),
                hire.createdAt(), hire.decidedAt(), hire.decidedBy());
    }

    private void emit(String type, Map<String, Object> data) {
        events.emit(type, data);
    }
}
