package de.augmentia.qoc.team.quarkus;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamSession;
import de.augmentia.qoc.team.port.TeamChatPort;
import de.augmentia.qoc.team.port.TeamChatResult;
import de.augmentia.qoc.team.store.TeamStore;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Team chat entry point. A session with a {@code team_session} row is a team
 * turn even while the flag is off: the facade then answers 409 instead of
 * silently degrading to a normal chat.
 */
@ApplicationScoped
public class QocTeamChatPort implements TeamChatPort {

    private final TeamStore store;
    private final TeamFacade team;

    @Inject
    public QocTeamChatPort(TeamStore store, TeamFacade team) {
        this.store = store;
        this.team = team;
    }

    @Override
    public boolean handles(SessionId session) {
        if (session == null) return false;
        return store.session(session)
                .filter(row -> row.archivedAt().isEmpty())
                .isPresent();
    }

    @Override
    public TeamChatResult prompt(SessionId session, String text, Principal principal) {
        TeamSession teamSession = team.sessionOf(session)
                .orElseThrow(() -> new TeamError.NotFound("team session"));
        CollaborationHint hint = team.route(teamSession.teamId(), text, principal);
        TeamAnswer answer = switch (hint.kind()) {
            case DIRECT -> team.answerDirect(teamSession.teamId(), text, principal);
            case DISCUSS -> team.discuss(teamSession.teamId(), text, principal);
            case DELEGATE -> team.delegate(teamSession.teamId(), text, principal);
        };
        return new TeamChatResult(answer.text(), "stop", answer.inputTokens(), answer.outputTokens());
    }
}
