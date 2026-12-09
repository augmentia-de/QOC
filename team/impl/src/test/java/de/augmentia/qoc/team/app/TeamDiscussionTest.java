package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TeamDiscussionTest {

    private final AgentId lead = AgentId.create();
    private final AgentId dev = AgentId.create();
    private final ProjectId project = ProjectId.parse("prj_" + "e".repeat(64));

    private Team team() {
        return new Team(new TeamId("t"), project, "Team", "", lead, TeamPolicy.defaults(),
                "", Instant.EPOCH, de.augmentia.oc.engine.core.model.Option.none());
    }

    private static final class ScriptedSessions extends TeamTestSupport.FakeSessions {
        final Deque<String> replies = new ArrayDeque<>();

        @Override
        public de.augmentia.qoc.team.port.SessionResult run(AgentId agent, String prompt,
                                                           de.augmentia.qoc.team.port.SessionOptions options,
                                                           Principal principal) {
            prompts.add(prompt);
            String reply = replies.isEmpty() ? "contribution" : replies.removeFirst();
            return new de.augmentia.qoc.team.port.SessionResult(reply,
                    de.augmentia.oc.engine.core.model.SessionId.create(), 1, 1);
        }
    }

    @Test
    void passKeepsTheLastContribution() {
        ScriptedSessions sessions = new ScriptedSessions();
        sessions.replies.add("[PASS]");
        sessions.replies.add("real answer");
        TeamAnswer answer = new TeamDiscussion(sessions)
                .discuss(team(), "q", List.of(lead, dev), Principal.anonymous(), TeamPolicy.defaults());
        assertThat(answer.text()).isEqualTo("real answer");
        assertThat(answer.contributors()).containsExactly(dev);
    }

    @Test
    void askUserStopsTheDiscussion() {
        ScriptedSessions sessions = new ScriptedSessions();
        sessions.replies.add("Which environment? [ASK_USER]");
        TeamAnswer answer = new TeamDiscussion(sessions)
                .discuss(team(), "q", List.of(lead, dev), Principal.anonymous(), TeamPolicy.defaults());
        assertThat(answer.meta()).containsEntry("waitingForUser", true);
        assertThat(answer.text()).contains("Which environment?");
        assertThat(sessions.prompts).hasSize(1);
    }

    @Test
    void summaryIsRequestedOnlyWithTwoContributors() {
        ScriptedSessions sessions = new ScriptedSessions();
        sessions.replies.add("lead answer");
        sessions.replies.add("dev answer");
        sessions.replies.add("summary");
        TeamAnswer answer = new TeamDiscussion(sessions)
                .discuss(team(), "q", List.of(lead, dev), Principal.anonymous(), TeamPolicy.defaults());
        assertThat(answer.text()).isEqualTo("summary");
        assertThat(answer.contributors()).containsExactly(lead, dev);
        assertThat(answer.inputTokens()).isEqualTo(3);
    }

    @Test
    void turnAndPerAgentLimitsAreEnforced() {
        ScriptedSessions sessions = new ScriptedSessions();
        for (int i = 0; i < 20; i++) sessions.replies.add("r" + i);
        TeamDiscussion discussion = new TeamDiscussion(sessions);
        TeamAnswer answer = discussion.discuss(team(), "q",
                List.of(lead, dev), Principal.anonymous(),
                new TeamPolicy("auto", "ask", 3, 2, 1, 64));
        assertThat(answer.meta()).containsEntry("turns", 2);
        assertThat(sessions.prompts).hasSize(3); // two turns + summary
    }
}
