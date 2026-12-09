package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamSession;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.store.TeamSessionRow;
import de.augmentia.qoc.team.store.TeamStore;

import java.util.Optional;

/** Session lifecycle: every team chat needs a {@code team_session} row. */
final class TeamSessionService {

    private final TeamStore store;
    private final AgentDirectory agents;
    private final SessionGateway sessions;
    private final Clock clock;

    TeamSessionService(TeamStore store, AgentDirectory agents, SessionGateway sessions, Clock clock) {
        this.store = store;
        this.agents = agents;
        this.sessions = sessions;
        this.clock = clock;
    }

    TeamSession openSession(TeamId teamId, Principal principal) {
        Team team = store.find(teamId).orElseThrow(() -> new TeamError.NotFound("team"));
        if (team.archived()) throw new TeamError.Conflict("team is archived");
        if (!agents.mayUse(team.leadAgentId(), principal, team.projectId())) {
            throw new TeamError.Forbidden("not a team member");
        }
        SessionId session = sessions.createSession(team.leadAgentId(),
                new SessionOptions("team-chat", "", 0), principal);
        store.inTransaction(tx -> {
            tx.saveSession(new TeamSessionRow(session, teamId, clock.now(),
                    de.augmentia.oc.engine.core.model.Option.none()));
            return null;
        });
        return new TeamSession(teamId, session);
    }

    TeamSession attachSession(TeamId teamId, SessionId session, Principal principal) {
        if (session == null) throw new TeamError.Invalid("session id must not be null");
        Team team = store.find(teamId).orElseThrow(() -> new TeamError.NotFound("team"));
        if (team.archived()) throw new TeamError.Conflict("team is archived");
        if (!agents.mayUse(team.leadAgentId(), principal, team.projectId())) {
            throw new TeamError.Forbidden("not a team member");
        }
        if (!sessions.mayAccess(session, principal)) {
            throw new TeamError.Forbidden("not the owner of this session");
        }
        Optional<TeamSessionRow> existing = store.session(session);
        if (existing.isPresent() && !existing.get().teamId().equals(teamId)) {
            throw new TeamError.Conflict("session belongs to another team");
        }
        store.inTransaction(tx -> {
            tx.saveSession(new TeamSessionRow(session, teamId, clock.now(),
                    de.augmentia.oc.engine.core.model.Option.none()));
            return null;
        });
        return new TeamSession(teamId, session);
    }

    Optional<TeamSession> sessionOf(SessionId session) {
        if (session == null) return Optional.empty();
        return store.session(session).map(row -> new TeamSession(row.teamId(), row.sessionId()));
    }
}
