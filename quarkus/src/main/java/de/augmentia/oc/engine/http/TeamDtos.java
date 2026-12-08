package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamSpec;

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
            Boolean persistAgents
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
                return new TeamSpec(project, name, description,
                        packId == null || packId.isBlank() ? Option.none() : Option.some(packId),
                        mapped, names, answers, effective, workspaceHint,
                        Boolean.TRUE.equals(persistAgents));
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid(e.getMessage());
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemberDto(String agentId, String role, Boolean lead) {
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
