package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.DecisionRequest;
import de.augmentia.oc.engine.core.model.DecisionResult;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.port.AgentInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Advisory routing. The decision model is consulted when available; otherwise
 * a bounded heuristic picks one specialist or a discussion of at most three
 * speakers. The hint never authorizes execution.
 */
final class TeamRouter {

    private static final Set<String> COMPLEX_WORDS = Set.of(
            "plan", "planung", "architecture", "architektur", "review", "refactor",
            "migration", "compare", "vergleiche", "vs", "design", "konzept", "strategie",
            "analyse", "analysis", "konflikt", "tradeoff", "entscheidung");

    private static final Set<String> SETTLED_WORDS = Set.of(
            "how", "wie", "what", "was", "where", "wo", "when", "wann", "status",
            "explain", "erkläre", "zeige", "show");

    private final DecisionModel decisions;

    TeamRouter(DecisionModel decisions) {
        this.decisions = decisions;
    }

    CollaborationHint route(Team team, List<AgentInfo> roster, String prompt, TeamPolicy policy) {
        String text = prompt == null ? "" : prompt;
        TeamPolicy effective = policy == null ? TeamPolicy.defaults() : policy;
        List<AgentInfo> usable = roster == null ? List.of() : roster.stream()
                .filter(a -> !a.id().equals(team.leadAgentId()))
                .toList();
        AgentInfo lead = roster == null ? null : roster.stream()
                .filter(a -> a.id().equals(team.leadAgentId())).findFirst().orElse(null);

        if (decisions != null && decisions.isAvailable()) {
            try {
                DecisionResult result = decisions.decide(new DecisionRequest(
                        "team_route", text, List.of(), rosterText(roster),
                        Map.of("agents", rosterNames(roster), "lead", team.leadAgentId().value())));
                Optional<CollaborationHint> parsed = parse(result, roster, team);
                if (parsed.isPresent()) return parsed.get();
            } catch (RuntimeException ignored) {
                // A broken decision model must not break routing; fall through.
            }
        }

        switch (effective.routingMode()) {
            case "direct" -> {
                AgentInfo best = pick(text, usable, lead);
                return direct(best, lead);
            }
            case "discuss" -> {
                return discuss(team, text, usable, lead);
            }
            case "delegate" -> {
                AgentInfo best = pick(text, usable, lead);
                if (best == null) return direct(null, lead);
                return new CollaborationHint(CollaborationHint.Kind.DELEGATE, List.of(best.id()),
                        "delegation was requested");
            }
            default -> {
                AgentInfo best = pick(text, usable, lead);
                if (roster == null || roster.size() <= 1 || !isComplex(text)
                        || settlesWithoutDiscussion(text, best)) {
                    return direct(best, lead);
                }
                return discuss(team, text, usable, lead);
            }
        }
    }

    private CollaborationHint direct(AgentInfo best, AgentInfo lead) {
        AgentId speaker = best != null ? best.id() : lead != null ? lead.id() : null;
        List<AgentId> speakers = speaker == null ? List.of() : List.of(speaker);
        return new CollaborationHint(CollaborationHint.Kind.DIRECT, speakers,
                "one specialist is enough");
    }

    private CollaborationHint discuss(Team team, String text, List<AgentInfo> usable, AgentInfo lead) {
        List<AgentId> speakers = new ArrayList<>();
        speakers.add(team.leadAgentId());
        for (AgentInfo candidate : scored(text, usable)) {
            if (speakers.size() >= 3) break;
            if (!speakers.contains(candidate.id())) speakers.add(candidate.id());
        }
        if (speakers.size() == 1) {
            return new CollaborationHint(CollaborationHint.Kind.DIRECT, speakers,
                    "nobody else adds anything");
        }
        return new CollaborationHint(CollaborationHint.Kind.DISCUSS, speakers,
                "several perspectives asked for");
    }

    private Optional<CollaborationHint> parse(DecisionResult result, List<AgentInfo> roster, Team team) {
        if (result == null || result.answer() == null || result.answer().isBlank()) return Optional.empty();
        String answer = result.answer().toLowerCase(Locale.ROOT);
        CollaborationHint.Kind kind = answer.contains("discuss") ? CollaborationHint.Kind.DISCUSS
                : answer.contains("delegate") ? CollaborationHint.Kind.DELEGATE
                : answer.contains("direct") ? CollaborationHint.Kind.DIRECT
                : null;
        if (kind == null) return Optional.empty();
        List<AgentId> speakers = new ArrayList<>();
        if (roster != null) {
            for (AgentInfo agent : roster) {
                if (answer.contains(agent.name().toLowerCase(Locale.ROOT))
                        || answer.contains(agent.id().value())) {
                    speakers.add(agent.id());
                }
            }
        }
        if (speakers.isEmpty()) speakers.add(team.leadAgentId());
        if (kind == CollaborationHint.Kind.DISCUSS) {
            if (!speakers.contains(team.leadAgentId())) speakers.add(0, team.leadAgentId());
            if (speakers.size() > 3) speakers = new ArrayList<>(speakers.subList(0, 3));
        } else {
            speakers = new ArrayList<>(List.of(speakers.get(0)));
        }
        return Optional.of(new CollaborationHint(kind, speakers, "decision model"));
    }

    private static String rosterText(List<AgentInfo> roster) {
        StringBuilder out = new StringBuilder();
        if (roster == null) return "";
        for (AgentInfo agent : roster) {
            out.append(agent.name()).append(" (").append(agent.role()).append(")\n");
        }
        return out.toString();
    }

    private static List<String> rosterNames(List<AgentInfo> roster) {
        List<String> names = new ArrayList<>();
        if (roster == null) return names;
        for (AgentInfo agent : roster) names.add(agent.name());
        return names;
    }

    private static AgentInfo pick(String prompt, List<AgentInfo> usable, AgentInfo lead) {
        List<AgentInfo> scored = scored(prompt, usable);
        if (!scored.isEmpty()) return scored.get(0);
        return lead;
    }

    /** Keyword score over name and role; stable order for equal scores. */
    private static List<AgentInfo> scored(String prompt, List<AgentInfo> usable) {
        if (usable == null || usable.isEmpty()) return List.of();
        String text = prompt == null ? "" : prompt.toLowerCase(Locale.ROOT);
        List<AgentInfo> sorted = new ArrayList<>(usable);
        sorted.sort((a, b) -> Integer.compare(score(text, b), score(text, a)));
        return sorted;
    }

    private static int score(String text, AgentInfo agent) {
        int score = 0;
        for (String word : (agent.name() + " " + agent.role()).toLowerCase(Locale.ROOT).split("[^a-z0-9äöüß]+")) {
            if (word.length() >= 3 && text.contains(word)) score++;
        }
        return score;
    }

    private static boolean isComplex(String prompt) {
        String text = prompt == null ? "" : prompt.toLowerCase(Locale.ROOT);
        for (String word : COMPLEX_WORDS) {
            if (text.contains(word)) return true;
        }
        return text.split("[.!?]").length > 2;
    }

    private static boolean settlesWithoutDiscussion(String prompt, AgentInfo best) {
        String text = prompt == null ? "" : prompt.toLowerCase(Locale.ROOT);
        for (String word : SETTLED_WORDS) {
            if (text.startsWith(word + " ") || text.contains(" " + word + " ")) return best != null;
        }
        return false;
    }
}
