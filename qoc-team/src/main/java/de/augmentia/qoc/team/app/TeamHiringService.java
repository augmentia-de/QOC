package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.HireDecision;
import de.augmentia.qoc.team.api.HireId;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamHire;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.MessageDirectory;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.team.store.TeamStore;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Hiring policy: evidence check, ask/auto mode, daily cap, team size, denial
 * memory and capability clamping through {@link AgentDirectory}.
 */
final class TeamHiringService {

    static final int MAX_TEAM_SIZE = 6;
    static final int MIN_SIMILAR_REQUESTS = 3;
    static final Duration DENIAL_MEMORY = Duration.ofDays(30);

    private final TeamStore store;
    private final AgentDirectory agents;
    private final MessageDirectory messages;
    private final Clock clock;

    TeamHiringService(TeamStore store, AgentDirectory agents, MessageDirectory messages, Clock clock) {
        this.store = store;
        this.agents = agents;
        this.messages = messages;
        this.clock = clock;
    }

    HireDecision propose(Team team, HireProposal proposal, Principal principal) {
        if (proposal == null) throw new TeamError.Invalid("proposal must not be null");
        Evidence evidence = HiringEvidence.check(proposal, team.projectId(), messages, team);
        String roleKey = TeamProvisioner.roleKey(proposal.role(), proposal.name());
        Optional<Instant> denied = store.denial(team.id(), roleKey);
        if (denied.isPresent() && denied.get().isAfter(clock.now().minus(DENIAL_MEMORY))) {
            throw new TeamError.PolicyDenied("this role was denied recently");
        }
        TeamPolicy policy = team.policy();
        if (store.members(team.id()).size() >= MAX_TEAM_SIZE) {
            throw new TeamError.PolicyDenied("the team already has " + MAX_TEAM_SIZE + " members");
        }
        String id = UUID.randomUUID().toString();
        TeamHire pending = new TeamHire(new HireId(id), team.id(), principal.id(),
                proposal.name(), proposal.role(), proposal.instructions(), proposal.model(),
                proposal.tools(), evidenceMeta(evidence), "pending", null, clock.now(), null, null);
        store.inTransaction(tx -> {
            tx.saveHire(pending);
            return null;
        });
        if ("auto".equals(policy.hiringMode())
                && autoHiresToday(team.id()) < policy.autoHireCapPerDay()) {
            return accept(pending, principal, "auto_accepted");
        }
        return new HireDecision(pending.id(), false, team.id(), List.of());
    }

    HireDecision decide(HireId hireId, boolean accept, Principal principal) {
        TeamHire hire = store.hire(hireId).orElseThrow(() -> new TeamError.NotFound("hire"));
        if (!"pending".equals(hire.status())) {
            throw new TeamError.Conflict("hire is already decided (" + hire.status() + ")");
        }
        Team team = store.find(hire.teamId()).orElseThrow(() -> new TeamError.NotFound("team"));
        if (!agents.mayCreateTeam(team.projectId(), principal)) {
            throw new TeamError.Forbidden("only a team owner may decide hires");
        }
        if (!accept) {
            store.inTransaction(tx -> {
                tx.saveHire(new TeamHire(hire.id(), hire.teamId(), hire.proposedBy(), hire.name(),
                        hire.role(), hire.instructions(), hire.model(), hire.tools(), hire.evidence(),
                        "denied", null, hire.createdAt(), clock.now(), principal.id()));
                tx.saveDenial(team.id(), TeamProvisioner.roleKey(hire.role(), hire.name()),
                        hire.name(), clock.now());
                return null;
            });
            return new HireDecision(hire.id(), false, team.id(), List.of());
        }
        return accept(hire, principal, "accepted");
    }

    private HireDecision accept(TeamHire hire, Principal principal, String status) {
        Team team = store.find(hire.teamId()).orElseThrow(() -> new TeamError.NotFound("team"));
        if (store.members(team.id()).size() >= MAX_TEAM_SIZE) {
            throw new TeamError.PolicyDenied("the team already has " + MAX_TEAM_SIZE + " members");
        }
        AgentId created = agents.create(new NewAgent(hire.name(), hire.role(), hire.instructions(),
                "", hire.model(), hire.tools(), false), principal);
        try {
            store.inTransaction(tx -> {
                tx.saveMember(team.id(), created, hire.role(), false);
                tx.saveHire(new TeamHire(hire.id(), hire.teamId(), hire.proposedBy(), hire.name(),
                        hire.role(), hire.instructions(), hire.model(), hire.tools(), hire.evidence(),
                        status, created, hire.createdAt(), clock.now(), principal.id()));
                return null;
            });
        } catch (RuntimeException e) {
            try {
                agents.remove(created, principal);
            } catch (RuntimeException ignored) {
                // best effort; the creation journal reports the hire row
            }
            throw e;
        }
        return new HireDecision(hire.id(), true, team.id(), List.of(created));
    }

    private int autoHiresToday(de.augmentia.qoc.team.api.TeamId teamId) {
        Instant start = clock.now().truncatedTo(ChronoUnit.DAYS);
        int count = 0;
        for (TeamHire hire : store.hires(teamId, null)) {
            if (!"auto_accepted".equals(hire.status())) continue;
            if (hire.decidedAt() != null && !hire.decidedAt().isBefore(start)) count++;
        }
        return count;
    }

    private static Map<String, Object> evidenceMeta(Evidence evidence) {
        return Map.of("basis", evidence.basis(), "needs", evidence.needs(),
                "gap", evidence.gap(), "similar", evidence.similarRequests());
    }

    record Evidence(String basis, List<String> needs, String gap, List<String> similarRequests) {
        Evidence {
            needs = needs == null ? List.of() : List.copyOf(needs);
            gap = gap == null ? "" : gap;
            similarRequests = similarRequests == null ? List.of() : List.copyOf(similarRequests);
        }
    }

    /** Evidence must name a real gap or at least three earlier person requests. */
    static final class HiringEvidence {

        private HiringEvidence() {
        }

        static Evidence check(HireProposal proposal, ProjectId project,
                              MessageDirectory messages, Team team) {
            Map<String, Object> evidence = proposal.evidence();
            String basis = String.valueOf(evidence.getOrDefault("basis", ""));
            return switch (basis) {
                case "specialist" -> {
                    List<String> needs = strings(evidence.get("needs"));
                    if (needs.isEmpty() || needs.stream().anyMatch(n ->
                            !Set.of("instructions", "tools", "schedule", "model").contains(n))) {
                        throw new TeamError.Invalid(
                                "evidence.needs must name instructions, tools, schedule or model");
                    }
                    String gap = String.valueOf(evidence.getOrDefault("gap", "")).trim();
                    if (gap.length() < 20) {
                        throw new TeamError.Invalid("evidence.gap must say what is missing");
                    }
                    yield new Evidence("specialist", needs, gap, List.of());
                }
                case "repeated" -> {
                    List<String> ids = strings(evidence.get("similar_requests"));
                    if (ids.size() < MIN_SIMILAR_REQUESTS) {
                        throw new TeamError.Invalid("evidence needs at least " + MIN_SIMILAR_REQUESTS
                                + " earlier requests");
                    }
                    if (messages == null) {
                        throw new TeamError.Invalid("this host cannot verify earlier requests");
                    }
                    for (String id : ids) {
                        MessageId messageId;
                        try {
                            messageId = MessageId.parse(id);
                        } catch (IllegalArgumentException e) {
                            throw new TeamError.Invalid("invalid message id: " + id);
                        }
                        if (!messages.isPersonMessage(messageId, project)) {
                            throw new TeamError.Invalid("not a message from the person here: " + id);
                        }
                    }
                    yield new Evidence("repeated", List.of(), "", ids);
                }
                default -> throw new TeamError.Invalid("evidence.basis must be specialist or repeated");
            };
        }

        private static List<String> strings(Object value) {
            if (!(value instanceof List<?> list)) return List.of();
            List<String> out = new ArrayList<>();
            for (Object item : list) {
                if (item != null && !String.valueOf(item).isBlank()) out.add(String.valueOf(item));
            }
            return List.copyOf(out);
        }
    }
}
