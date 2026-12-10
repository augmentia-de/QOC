package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.HireDecision;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamDeletion;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.team.api.TeamView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTTP request DTOs. They use nullable fields instead of the engine
 * {@link Option} type, so no client has to know the engine's optional shape.
 */
public final class TeamDtos {

    private TeamDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TeamSpecDto(
            String projectId,
            String name,
            String description,
            String packId,
            List<MemberDto> members,
            Map<String, String> names,
            Map<String, String> answers,
            PolicyDto policy,
            String workspaceHint,
            Map<String, SlotOverrideDto> overrides
    ) {
        public TeamSpec toSpec() {
            try {
                ProjectId project = ProjectId.parse(projectId);
                List<TeamMember> mapped = new ArrayList<>();
                if (members != null) {
                    for (MemberDto member : members) {
                        if (member == null) continue;
                        mapped.add(new TeamMember(de.augmentia.oc.engine.core.model.AgentId.parse(member.agentId()),
                                member.role(), Boolean.TRUE.equals(member.lead())));
                    }
                }
                TeamPolicy effective = policy == null ? TeamPolicy.defaults() : policy.toPolicy();
                Map<String, TeamSpec.SlotOverride> slotOverrides = new LinkedHashMap<>();
                if (overrides != null) {
                    overrides.forEach((slot, value) -> {
                        if (slot != null && value != null) slotOverrides.put(slot, value.toOverride());
                    });
                }
                return new TeamSpec(project, name, description,
                        packId == null || packId.isBlank() ? Option.none() : Option.some(packId),
                        mapped, names, answers, effective, workspaceHint, slotOverrides);
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid(e.getMessage());
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemberDto(String agentId, String role, Boolean lead) {
    }

    /** Prompt and tool wishes for one pack slot; the host clamps the tools. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SlotOverrideDto(String prompt, List<String> tools) {
        public TeamSpec.SlotOverride toOverride() {
            return new TeamSpec.SlotOverride(prompt, tools);
        }
    }

    /** Editable part of one team member. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemberUpdateDto(String prompt, List<String> tools) {
        public MemberUpdateDto {
            if (tools == null) tools = List.of();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PolicyDto(
            String routingMode,
            String hiringMode,
            Integer autoHireCapPerDay,
            Integer maxDiscussionTurns,
            Integer maxTurnsPerAgent,
            Integer maxDelegationsPerRequest
    ) {
        public TeamPolicy toPolicy() {
            TeamPolicy defaults = TeamPolicy.defaults();
            return new TeamPolicy(
                    routingMode == null ? defaults.routingMode() : routingMode,
                    hiringMode == null ? defaults.hiringMode() : hiringMode,
                    autoHireCapPerDay == null ? defaults.autoHireCapPerDay() : autoHireCapPerDay,
                    maxDiscussionTurns == null ? defaults.maxDiscussionTurns() : maxDiscussionTurns,
                    maxTurnsPerAgent == null ? defaults.maxTurnsPerAgent() : maxTurnsPerAgent,
                    maxDelegationsPerRequest == null ? defaults.maxDelegationsPerRequest()
                            : maxDelegationsPerRequest);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HireProposalDto(
            String name,
            String role,
            String instructions,
            String model,
            List<String> tools,
            String reason,
            Map<String, Object> evidence
    ) {
        public HireProposal toProposal() {
            return new HireProposal(name, role, instructions, model, tools, reason, evidence);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PromptDto(String prompt) {
        public String requirePrompt() {
            if (prompt == null || prompt.isBlank()) throw new TeamError.Invalid("prompt must not be blank");
            return prompt;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HintDto(String kind, List<String> speakers, String reason) {
        public de.augmentia.qoc.team.api.CollaborationHint toHint() {
            if (kind == null || kind.isBlank()) return null;
            de.augmentia.qoc.team.api.CollaborationHint.Kind parsed;
            try {
                parsed = de.augmentia.qoc.team.api.CollaborationHint.Kind.valueOf(
                        kind.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("unknown hint kind: " + kind);
            }
            List<de.augmentia.oc.engine.core.model.AgentId> ids = new ArrayList<>();
            if (speakers != null) {
                for (String speaker : speakers) {
                    try {
                        ids.add(de.augmentia.oc.engine.core.model.AgentId.parse(speaker));
                    } catch (IllegalArgumentException e) {
                        throw new TeamError.Invalid("invalid speaker id: " + speaker);
                    }
                }
            }
            return new de.augmentia.qoc.team.api.CollaborationHint(parsed, ids, reason);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AnswerDto(String prompt, HintDto hint) {
        public String requirePrompt() {
            if (prompt == null || prompt.isBlank()) throw new TeamError.Invalid("prompt must not be blank");
            return prompt;
        }

        public de.augmentia.qoc.team.api.CollaborationHint toHint() {
            return hint == null ? null : hint.toHint();
        }
    }

    /** Stable chat-facing view of a team; avoids record-id JSON objects. */
    public record TeamSummaryDto(
            String id,
            String name,
            String description,
            String projectId,
            String leadAgentId,
            int memberCount
    ) {
        public static TeamSummaryDto from(de.augmentia.qoc.team.api.TeamView view) {
            return new TeamSummaryDto(view.id().value(), view.name(), view.description(),
                    view.projectId().value(), view.leadAgentId().value(),
                    view.members() == null ? 0 : view.members().size());
        }
    }

    /** Session-to-team binding for the chat UI. */
    public record SessionTeamDto(String sessionId, String teamId, String teamName) {
    }

    /** Stable HTTP view of a team; all IDs are strings. */
    public record TeamViewDto(
            String id,
            String projectId,
            String name,
            String description,
            String leadAgentId,
            List<MemberViewDto> members,
            TeamPolicy policy,
            String createdAt
    ) {
        public static TeamViewDto from(TeamView view) {
            List<MemberViewDto> mapped = view.members() == null ? List.of()
                    : view.members().stream()
                    .map(member -> new MemberViewDto(member.agentId().value(), member.role(), member.lead()))
                    .toList();
            return new TeamViewDto(view.id().value(), view.projectId().value(), view.name(),
                    view.description(), view.leadAgentId().value(), mapped, view.policy(),
                    view.createdAt() == null ? "" : view.createdAt().toString());
        }
    }

    public record MemberViewDto(String agentId, String role, boolean lead) {
    }

    /**
     * Candidate for the team member picker: one catalogue agent the caller
     * may use, with tools and the persistence flag. Persistent agents are
     * editable through the agent store; ephemeral pack agents are marked
     * session-local by the UI.
     */
    public record AgentOptionDto(
            String id,
            String name,
            String role,
            List<String> tools,
            boolean persistent,
            String prompt
    ) {
        public static AgentOptionDto from(de.augmentia.qoc.team.port.AgentInfo info) {
            return new AgentOptionDto(info.id().value(), info.name(), info.role(),
                    info.tools(), info.persistent(), info.prompt());
        }
    }

    /** Stable HTTP view of a provisioning result; all IDs are strings. */
    public record TeamResultDto(
            String teamId,
            List<String> createdAgentIds,
            List<String> createdSkillIds,
            List<String> createdRoutineIds,
            String creationId
    ) {
        public static TeamResultDto from(TeamResult result) {
            return new TeamResultDto(result.teamId().value(),
                    result.createdAgentIds().stream()
                            .map(de.augmentia.oc.engine.core.model.AgentId::value).toList(),
                    result.createdSkillIds(), result.createdRoutineIds(),
                    result.creationId().value());
        }
    }

    /** Stable HTTP view of a team deletion; all IDs are strings. */
    public record TeamDeletionDto(
            String teamId,
            List<String> deletedAgentIds,
            List<String> keptAgentIds
    ) {
        public static TeamDeletionDto from(TeamDeletion deletion) {
            return new TeamDeletionDto(deletion.teamId(), deletion.deletedAgentIds(),
                    deletion.keptAgentIds());
        }
    }

    /** Stable HTTP view of a hire decision; all IDs are strings. */
    public record HireDecisionDto(
            String hireId,
            boolean accepted,
            String teamId,
            List<String> createdAgentIds
    ) {
        public static HireDecisionDto from(HireDecision decision) {
            return new HireDecisionDto(decision.hireId().value(), decision.accepted(),
                    decision.teamId().value(), decision.createdAgentIds().stream()
                    .map(de.augmentia.oc.engine.core.model.AgentId::value).toList());
        }
    }

    /** Advisory routing result with string speaker IDs. */
    public record CollaborationHintDto(
            String kind,
            List<String> suggestedSpeakers,
            String reason
    ) {
        public static CollaborationHintDto from(CollaborationHint hint) {
            return new CollaborationHintDto(hint.kind().name(),
                    hint.suggestedSpeakers().stream()
                            .map(de.augmentia.oc.engine.core.model.AgentId::value).toList(),
                    hint.reason());
        }
    }

    public static Map<String, Object> answerBody(de.augmentia.qoc.team.api.TeamAnswer answer) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", answer.text());
        body.put("contributors", answer.contributors().stream()
                .map(de.augmentia.oc.engine.core.model.AgentId::value).toList());
        body.put("inputTokens", answer.inputTokens());
        body.put("outputTokens", answer.outputTokens());
        body.put("meta", answer.meta());
        return body;
    }
}
