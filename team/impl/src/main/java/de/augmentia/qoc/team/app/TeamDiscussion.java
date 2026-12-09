package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.port.SessionGateway;
import de.augmentia.qoc.team.port.SessionOptions;
import de.augmentia.qoc.team.port.SessionResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bounded team discussion: hard turn limits, {@code [PASS]} and
 * {@code [ASK_USER]} markers, a defined last text and a lead summary once at
 * least two agents contributed.
 */
final class TeamDiscussion {

    static final int MAX_TURNS = 5;
    static final int MAX_TURNS_PER_AGENT = 2;
    static final String PASS = "[PASS]";
    static final String ASK_USER = "[ASK_USER]";

    private final SessionGateway sessions;

    TeamDiscussion(SessionGateway sessions) {
        if (sessions == null) throw new IllegalArgumentException("sessions must not be null");
        this.sessions = sessions;
    }

    TeamAnswer discuss(Team team, String prompt, List<AgentId> speakers, Principal principal,
                       TeamPolicy policy) {
        TeamPolicy effective = policy == null ? TeamPolicy.defaults() : policy;
        int maxTurns = Math.min(MAX_TURNS, effective.maxDiscussionTurns());
        int perAgent = Math.min(MAX_TURNS_PER_AGENT, effective.maxTurnsPerAgent());
        Deque<AgentId> queue = new ArrayDeque<>();
        if (speakers != null) {
            for (AgentId speaker : speakers) {
                if (speaker != null && !queue.contains(speaker)) queue.addLast(speaker);
            }
        }
        if (queue.isEmpty()) queue.addLast(team.leadAgentId());

        Map<AgentId, Integer> spoke = new HashMap<>();
        Set<AgentId> contributors = new LinkedHashSet<>();
        String lastContribution = "";
        String lastText = "";
        boolean waitingForUser = false;
        long inputTokens = 0;
        long outputTokens = 0;
        int turns = 0;

        while (!queue.isEmpty() && turns < maxTurns) {
            AgentId speaker = queue.removeFirst();
            if (spoke.getOrDefault(speaker, 0) >= perAgent) continue;
            turns++;
            SessionResult result = sessions.run(speaker,
                    discussionPrompt(prompt, team, speaker, lastContribution),
                    new SessionOptions("team-discussion", "", 1), principal);
            inputTokens += result.inputTokens();
            outputTokens += result.outputTokens();
            String reply = result.text() == null ? "" : result.text().trim();
            lastText = reply;
            if (reply.startsWith(PASS)) continue;
            if (reply.contains(ASK_USER) && turns == 1) {
                waitingForUser = true;
                break;
            }
            spoke.merge(speaker, 1, Integer::sum);
            contributors.add(speaker);
            lastContribution = reply;
        }

        String text;
        if (!waitingForUser && contributors.size() >= 2) {
            SessionResult summary = sessions.run(team.leadAgentId(),
                    summaryPrompt(prompt, contributors), new SessionOptions("team-summary", "", 1), principal);
            inputTokens += summary.inputTokens();
            outputTokens += summary.outputTokens();
            text = summary.text() == null || summary.text().isBlank()
                    ? lastContribution : summary.text();
        } else {
            text = lastContribution.isBlank() ? lastText : lastContribution;
        }
        Map<String, Object> meta = Map.of("turns", turns, "waitingForUser", waitingForUser);
        return new TeamAnswer(text, List.copyOf(contributors), inputTokens, outputTokens, meta);
    }

    private static String discussionPrompt(String prompt, Team team, AgentId speaker,
                                           String lastContribution) {
        StringBuilder out = new StringBuilder();
        out.append("Team: ").append(team.name()).append('\n')
                .append("Question: ").append(prompt == null ? "" : prompt).append('\n');
        if (!lastContribution.isBlank()) {
            out.append("Previous contribution: ").append(lastContribution).append('\n');
        }
        out.append("Add only what is missing. Answer exactly [PASS] if you add nothing. ")
                .append("Answer [ASK_USER] if the person must decide before the team can continue.");
        return out.toString();
    }

    private static String summaryPrompt(String prompt, Set<AgentId> contributors) {
        return "Summarize the team discussion for the person.\nQuestion: "
                + (prompt == null ? "" : prompt) + "\nContributors: " + contributors.size()
                + "\nGive one answer, no roleplay, no [PASS].";
    }
}
