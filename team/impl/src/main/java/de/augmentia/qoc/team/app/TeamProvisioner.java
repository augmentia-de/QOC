package de.augmentia.qoc.team.app;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.CreationId;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.PlannedAgent;
import de.augmentia.qoc.team.api.PlannedRoutine;
import de.augmentia.qoc.team.api.PlannedSkill;
import de.augmentia.qoc.team.api.TeamCreation;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamPreview;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.domain.Team;
import de.augmentia.qoc.team.domain.TeamPack;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.Clock;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.team.port.RoutineDefinition;
import de.augmentia.qoc.team.port.RoutineDirectory;
import de.augmentia.qoc.team.port.SkillDefinition;
import de.augmentia.qoc.team.port.SkillDirectory;
import de.augmentia.qoc.team.store.TeamPackSource;
import de.augmentia.qoc.team.store.TeamStore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side planner and provisioner. A client spec is never executed as a
 * plan: the provisioner validates the pack, plans the agents and writes the
 * creation journal before anything is marked applied.
 */
final class TeamProvisioner {

    private final TeamStore store;
    private final AgentDirectory agents;
    private final TeamPackSource packs;
    private final TeamPackValidator validator;
    private final SkillDirectory skills;
    private final RoutineDirectory routines;
    private final Clock clock;

    TeamProvisioner(TeamStore store, AgentDirectory agents, TeamPackSource packs,
                    TeamPackValidator validator, SkillDirectory skills, RoutineDirectory routines,
                    Clock clock) {
        if (store == null || agents == null || clock == null) {
            throw new IllegalArgumentException("store, agents and clock must not be null");
        }
        this.store = store;
        this.agents = agents;
        this.packs = packs;
        this.validator = validator == null ? new TeamPackValidator() : validator;
        this.skills = skills;
        this.routines = routines;
        this.clock = clock;
    }

    /** One pack by id, or null when the host does not carry it. Read-only. */
    TeamPack pack(String id) {
        if (id == null || id.isBlank() || packs == null) return null;
        return packs.find(id).orElse(null);
    }

    TeamPreview preview(TeamSpec spec, Principal principal) {
        if (spec == null) throw new TeamError.Invalid("spec must not be null");
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<PlannedAgent> planned = new ArrayList<>();
        List<PlannedSkill> plannedSkills = new ArrayList<>();
        List<PlannedRoutine> plannedRoutines = new ArrayList<>();
        TeamPack pack = null;

        if (spec.packId().isPresent()) {
            String id = spec.packId().orElse("");
            pack = packs == null ? null : packs.find(id).orElse(null);
            if (pack == null) {
                errors.add("unknown pack: " + id);
            } else {
                TeamPackValidator.ValidationResult result = validator.validate(pack);
                errors.addAll(result.errors());
                for (TeamPack.PackAgent agent : pack.agents()) {
                    String name = spec.names().getOrDefault(agent.slot(), agent.name());
                    planned.add(new PlannedAgent(agent.slot(), name, agent.role(), agent.model(),
                            List.of()));
                }
                for (TeamPack.PackSkill skill : pack.skills()) {
                    plannedSkills.add(new PlannedSkill(skill.owner(), skill.name()));
                }
                for (TeamPack.PackRoutine routine : pack.routines()) {
                    plannedRoutines.add(new PlannedRoutine(routine.owner(), routine.name(), routine.cron()));
                }
                if (!spec.members().isEmpty()) {
                    errors.add("a spec either names a pack or lists members, not both");
                }
                if (!pack.skills().isEmpty() && skills == null) {
                    errors.add("the host has no skill directory; packs with skills cannot be applied");
                }
                if (!pack.routines().isEmpty() && routines == null) {
                    errors.add("the host has no routine directory; packs with routines cannot be applied");
                }
                if (!pack.workspaceHint().isBlank()) {
                    warnings.add("workspace hint is display-only: " + pack.workspaceHint());
                }
            }
        } else {
            if (spec.members().isEmpty()) {
                errors.add("a spec needs a pack or at least one member");
            }
            Map<String, Boolean> seen = new LinkedHashMap<>();
            long leads = spec.members().stream().filter(TeamMember::lead).count();
            if (!spec.members().isEmpty() && leads != 1) {
                errors.add("exactly one member must be the lead");
            }
            for (TeamMember member : spec.members()) {
                if (seen.put(member.agentId().value(), Boolean.TRUE) != null) {
                    errors.add("duplicate member: " + member.agentId().value());
                    continue;
                }
                Optional<AgentInfo> info = agents.find(member.agentId());
                if (info.isEmpty()) {
                    errors.add("unknown agent: " + member.agentId().value());
                } else if (!agents.mayUse(member.agentId(),
                        principal == null ? Principal.anonymous() : principal, spec.projectId())) {
                    errors.add("agent is not usable by the caller: " + member.agentId().value());
                } else {
                    planned.add(new PlannedAgent(member.role(), info.get().name(),
                            member.role(), "auto", info.get().tools()));
                }
            }
        }

        boolean requiresApproval = spec.persistAgents();
        String approvalReason = requiresApproval
                ? "global agent persistence needs an owner approval" : "";
        return new TeamPreview(sha256(spec, planned), planned, plannedSkills, plannedRoutines,
                warnings, errors, requiresApproval, approvalReason);
    }

    TeamResult apply(TeamSpec spec, IdempotencyKey key, Principal principal) {
        final Principal who = principal == null ? Principal.anonymous() : principal;
        if (!agents.mayCreateTeam(spec.projectId(), who)) {
            throw new TeamError.Forbidden("only a team owner may create a team here");
        }
        TeamPreview preview = preview(spec, principal);
        if (!preview.ok()) throw new TeamError.Invalid(String.join("; ", preview.errors()));
        if (preview.requiresApproval()) {
            // Security decision: without a wired approval source the request is
            // rejected, never silently downgraded.
            throw new TeamError.PolicyDenied("approval required: " + preview.approvalReason());
        }

        List<AgentId> made = new ArrayList<>();
        List<String> createdSkills = new ArrayList<>();
        List<String> createdRoutines = new ArrayList<>();
        try {
            TeamCreation creation = store.inTransaction(tx -> {
                if (key != null) {
                    Optional<TeamCreation> prior = tx.creationByKey(spec.projectId(), key);
                    if (prior.isPresent()) {
                        TeamCreation existing = prior.get();
                        if (!existing.requestSha256().equals(preview.sha256())) {
                            throw new TeamError.Conflict("idempotency key reused with another body");
                        }
                        return existing;
                    }
                }
                TeamId teamId = new TeamId(UUID.randomUUID().toString());
                TeamPack pack = spec.packId().isPresent()
                        ? packs.find(spec.packId().orElse("")).orElse(null)
                        : null;
                Map<String, AgentId> bySlot = new LinkedHashMap<>();
                AgentId leadId = null;
                if (pack != null) {
                    for (TeamPack.PackAgent planned : pack.agents()) {
                        String name = spec.names().getOrDefault(planned.slot(), planned.name());
                        AgentId id = agents.create(new NewAgent(name, planned.role(), planned.persona(),
                                planned.soul(), planned.model(), List.of(), spec.persistAgents()), who);
                        made.add(id);
                        bySlot.put(planned.slot(), id);
                        if (planned.lead()) leadId = id;
                    }
                } else {
                    for (TeamMember member : spec.members()) {
                        bySlot.put(member.role(), member.agentId());
                        if (member.lead()) leadId = member.agentId();
                    }
                }
                if (leadId == null) throw new TeamError.Invalid("team has no lead");
                Team team = new Team(teamId, spec.projectId(), spec.name(), spec.description(),
                        leadId, spec.policy(), spec.workspaceHint(), clock.now(), Option.none());
                tx.save(team);
                if (pack != null) {
                    for (TeamPack.PackAgent planned : pack.agents()) {
                        tx.saveMember(teamId, bySlot.get(planned.slot()), planned.role(), planned.lead());
                    }
                    for (TeamPack.PackSkill skill : pack.skills()) {
                        AgentId owner = bySlot.get(skill.owner());
                        if (owner == null) throw new TeamError.Invalid("skill owner slot is missing");
                        createdSkills.add(skills.create(new SkillDefinition(owner, skill.name(),
                                skill.description(), skill.body()), who));
                    }
                    for (TeamPack.PackRoutine routine : pack.routines()) {
                        AgentId owner = bySlot.get(routine.owner());
                        if (owner == null) throw new TeamError.Invalid("routine owner slot is missing");
                        createdRoutines.add(routines.create(new RoutineDefinition(owner, routine.name(),
                                routine.cron(), routine.prompt(), false), who));
                    }
                } else {
                    for (TeamMember member : spec.members()) {
                        tx.saveMember(teamId, member.agentId(), member.role(), member.lead());
                    }
                }
                TeamResult result = new TeamResult(teamId, List.copyOf(made),
                        createdSkills, createdRoutines, new CreationId(UUID.randomUUID().toString()));
                TeamCreation pending = new TeamCreation(result.creationId(), teamId, preview.sha256(),
                        result, "pending", clock.now(), clock.now().plus(24, ChronoUnit.HOURS));
                tx.saveCreation(pending);
                tx.saveIdempotencyKey(result.creationId(), key);
                return pending;
            });
            store.inTransaction(tx -> {
                tx.markCreation(creation.id(), "applied");
                return null;
            });
            return creation.result();
        } catch (RuntimeException e) {
            for (AgentId id : made) {
                try {
                    agents.remove(id, who);
                } catch (RuntimeException ignored) {
                    // compensation is best effort; the reconciler reports leftovers
                }
            }
            throw e;
        }
    }

    /** Canonical request hash: identical requests share a creation, different ones conflict. */
    static String sha256(TeamSpec spec, List<PlannedAgent> planned) {
        StringBuilder canonical = new StringBuilder();
        canonical.append(spec.projectId().value()).append('\n')
                .append(spec.name()).append('\n')
                .append(spec.description()).append('\n')
                .append(spec.packId().orElse("")).append('\n')
                .append(spec.persistAgents()).append('\n')
                .append(spec.workspaceHint()).append('\n');
        spec.members().stream().sorted((a, b) -> a.agentId().value().compareTo(b.agentId().value()))
                .forEach(m -> canonical.append("m:").append(m.agentId().value()).append(':')
                        .append(m.role()).append(':').append(m.lead()).append('\n'));
        new java.util.TreeMap<>(spec.names()).forEach((k, v) ->
                canonical.append("n:").append(k).append('=').append(v).append('\n'));
        new java.util.TreeMap<>(spec.answers()).forEach((k, v) ->
                canonical.append("a:").append(k).append('=').append(v).append('\n'));
        TeamPolicy p = spec.policy();
        canonical.append(p.routingMode()).append(':').append(p.hiringMode()).append(':')
                .append(p.autoHireCapPerDay()).append(':').append(p.maxDiscussionTurns()).append(':')
                .append(p.maxTurnsPerAgent()).append(':').append(p.maxDelegationsPerRequest()).append('\n');
        for (PlannedAgent agent : planned) {
            canonical.append("p:").append(agent.slot()).append(':').append(agent.name()).append(':')
                    .append(agent.role()).append(':').append(agent.model()).append(':')
                    .append(String.join(",", agent.tools())).append('\n');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    static String roleKey(String role, String name) {
        String base = role == null || role.isBlank() ? name : role;
        return base == null ? "" : base.trim().toLowerCase(Locale.ROOT);
    }
}
