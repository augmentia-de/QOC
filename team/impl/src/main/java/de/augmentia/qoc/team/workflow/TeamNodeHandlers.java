package de.augmentia.qoc.team.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.HireDecision;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.IdempotencyKey;
import de.augmentia.qoc.team.api.TeamAnswer;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamId;
import de.augmentia.qoc.team.api.TeamMember;
import de.augmentia.qoc.team.api.TeamPolicy;
import de.augmentia.qoc.team.api.TeamResult;
import de.augmentia.qoc.team.api.TeamSpec;
import de.augmentia.qoc.workflowrunner.model.ErrorCode;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeCallContext;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Handlers of the four team nodes. */
final class TeamNodeHandlers {

    private static final ObjectMapper JSON = new ObjectMapper();

    private TeamNodeHandlers() {
    }

    static NodeHandler apply(TeamFacade team) {
        return new ApplyHandler(team);
    }

    static NodeHandler discuss(TeamFacade team) {
        return new DiscussHandler(team);
    }

    static NodeHandler delegate(TeamFacade team) {
        return new DelegateHandler(team);
    }

    static NodeHandler hire(TeamFacade team) {
        return new HireHandler(team);
    }

    private abstract static class TeamHandler implements NodeHandler {

        protected final TeamFacade team;

        TeamHandler(TeamFacade team) {
            this.team = team;
        }

        @Override
        public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 WorkflowContext ctx, String input) {
            return retry("TEAM_NODE_CONTEXT_MISSING", "this node needs the workflow call context");
        }

        protected static Map<String, Object> args(WorkflowDefinition.Node node, String input) {
            Map<String, Object> merged = new LinkedHashMap<>();
            if (input != null && input.trim().startsWith("{")) {
                try {
                    merged.putAll(JSON.readValue(input, new TypeReference<Map<String, Object>>() {}));
                } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                    // The input is not JSON; node args are authoritative.
                }
            }
            if (node != null && node.data() != null && node.data().args() != null) {
                merged.putAll(node.data().args());
            }
            return merged;
        }

        protected static TeamId teamId(Map<String, Object> args) {
            Object raw = args.get("team_id");
            if (raw == null || String.valueOf(raw).isBlank()) {
                throw new TeamError.Invalid("team_id is required");
            }
            return new TeamId(String.valueOf(raw));
        }

        protected static ProjectId projectId(Map<String, Object> args) {
            Object raw = args.get("project_id");
            if (raw == null || String.valueOf(raw).isBlank()) {
                throw new TeamError.Invalid("project_id is required");
            }
            try {
                return ProjectId.parse(String.valueOf(raw));
            } catch (IllegalArgumentException e) {
                throw new TeamError.Invalid("invalid project_id: " + raw);
            }
        }

        protected static NodeResult ok(String text, Map<String, Object> structured) {
            return new NodeResult(text, structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    GlobalStatus.SUCCESS, null, "");
        }

        protected static NodeResult policy(String code, String message) {
            return new NodeResult(message, Map.of("code", code), null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    GlobalStatus.POLICY_REJECTED, ErrorCode.ERR_POLICY_VIOLATION, code);
        }

        protected static NodeResult retry(String code, String message) {
            return new NodeResult(message, Map.of("code", code), null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    GlobalStatus.RETRYABLE_FAILURE, ErrorCode.fromString(code), code);
        }
    }

    private static final class ApplyHandler extends TeamHandler {

        ApplyHandler(TeamFacade team) {
            super(team);
        }

        @Override
        public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 WorkflowContext ctx, String input, NodeCallContext call) {
            try {
                Map<String, Object> args = args(node, input);
                TeamSpec spec = spec(args, call.principal());
                String key = call.idempotencyKey().isBlank()
                        ? "team:" + call.nodeId() : call.idempotencyKey();
                TeamResult result = team.apply(spec, new IdempotencyKey(key), call.principal());
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("team_id", result.teamId().value());
                out.put("agent_ids", result.createdAgentIds().stream().map(AgentId::value).toList());
                out.put("skill_ids", result.createdSkillIds());
                out.put("routine_ids", result.createdRoutineIds());
                out.put("creation_id", result.creationId().value());
                ctx.setNodeOutput(node.id(), out);
                return ok("team created", out);
            } catch (TeamError.PolicyDenied | TeamError.Forbidden e) {
                return policy("TEAM_POLICY_DENIED", e.getMessage());
            } catch (TeamError.Invalid | TeamError.NotFound | TeamError.Disabled e) {
                return policy("TEAM_REJECTED", e.getMessage());
            } catch (TeamError.Conflict e) {
                return retry("TEAM_CONFLICT", e.getMessage());
            } catch (RuntimeException e) {
                return retry("TEAM_FAILED", "team apply failed: " + e.getMessage());
            }
        }

        private static TeamSpec spec(Map<String, Object> args, Principal principal) {
            String name = String.valueOf(args.getOrDefault("name", ""));
            List<TeamMember> members = members(args.get("members"));
            Map<String, String> names = strings(args.get("names"));
            Map<String, String> answers = strings(args.get("answers"));
            TeamPolicy policy = policy(args.get("policy"));
            Object pack = args.get("pack_id");
            String description = String.valueOf(args.getOrDefault("description", ""));
            String workspace = String.valueOf(args.getOrDefault("workspace_hint", ""));
            return new TeamSpec(projectId(args), name, description,
                    pack == null || String.valueOf(pack).isBlank()
                            ? Option.none() : Option.some(String.valueOf(pack)),
                    members, names, answers, policy, workspace, overrides(args.get("overrides")));
        }

        /** {@code overrides: {slot: {prompt, tools[]}}} for pack agents. */
        private static Map<String, TeamSpec.SlotOverride> overrides(Object value) {
            if (!(value instanceof Map<?, ?> map) || map.isEmpty()) return Map.of();
            Map<String, TeamSpec.SlotOverride> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getValue() instanceof Map<?, ?> slot)) continue;
                List<String> tools = new ArrayList<>();
                if (slot.get("tools") instanceof List<?> list) {
                    for (Object tool : list) if (tool != null) tools.add(String.valueOf(tool));
                }
                out.put(String.valueOf(entry.getKey()),
                        new TeamSpec.SlotOverride(str(slot.get("prompt"), ""), tools));
            }
            return out;
        }

        @SuppressWarnings("unchecked")
        private static TeamPolicy policy(Object value) {
            if (!(value instanceof Map<?, ?> map) || map.isEmpty()) return TeamPolicy.defaults();
            TeamPolicy defaults = TeamPolicy.defaults();
            return new TeamPolicy(
                    str(map.get("routingMode"), defaults.routingMode()),
                    str(map.get("hiringMode"), defaults.hiringMode()),
                    integer(map.get("autoHireCapPerDay"), defaults.autoHireCapPerDay()),
                    integer(map.get("maxDiscussionTurns"), defaults.maxDiscussionTurns()),
                    integer(map.get("maxTurnsPerAgent"), defaults.maxTurnsPerAgent()),
                    integer(map.get("maxDelegationsPerRequest"), defaults.maxDelegationsPerRequest()));
        }

        private static List<TeamMember> members(Object value) {
            if (!(value instanceof List<?> list)) return List.of();
            List<TeamMember> out = new ArrayList<>();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) continue;
                AgentId id;
                try {
                    id = AgentId.parse(str(map.get("agent_id"), ""));
                } catch (IllegalArgumentException e) {
                    throw new TeamError.Invalid("invalid agent_id in members");
                }
                out.add(new TeamMember(id, str(map.get("role"), ""),
                        Boolean.parseBoolean(String.valueOf(map.get("lead")))));
            }
            return List.copyOf(out);
        }

        private static Map<String, String> strings(Object value) {
            if (!(value instanceof Map<?, ?> map)) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                out.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
            }
            return out;
        }

        private static String str(Object value, String fallback) {
            return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
        }

        private static int integer(Object value, int fallback) {
            if (value instanceof Number number) return number.intValue();
            try {
                return value == null ? fallback : Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
    }

    private static final class DiscussHandler extends TeamHandler {

        DiscussHandler(TeamFacade team) {
            super(team);
        }

        @Override
        public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 WorkflowContext ctx, String input, NodeCallContext call) {
            try {
                Map<String, Object> args = args(node, input);
                TeamId teamId = teamId(args);
                String prompt = String.valueOf(args.getOrDefault("prompt", input == null ? "" : input));
                TeamAnswer answer = team.discuss(teamId, prompt, call.principal());
                Map<String, Object> out = answer(answer);
                ctx.setNodeOutput(node.id(), out);
                return ok(answer.text(), out);
            } catch (TeamError.PolicyDenied | TeamError.Forbidden e) {
                return policy("TEAM_POLICY_DENIED", e.getMessage());
            } catch (TeamError.Invalid | TeamError.NotFound | TeamError.Disabled e) {
                return policy("TEAM_REJECTED", e.getMessage());
            } catch (TeamError.Conflict e) {
                return retry("TEAM_CONFLICT", e.getMessage());
            } catch (RuntimeException e) {
                return retry("TEAM_FAILED", "team discussion failed: " + e.getMessage());
            }
        }
    }

    private static final class DelegateHandler extends TeamHandler {

        DelegateHandler(TeamFacade team) {
            super(team);
        }

        @Override
        public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 WorkflowContext ctx, String input, NodeCallContext call) {
            try {
                Map<String, Object> args = args(node, input);
                TeamId teamId = teamId(args);
                String prompt = String.valueOf(args.getOrDefault("prompt", input == null ? "" : input));
                TeamAnswer answer = team.delegate(teamId, prompt, call.principal());
                Map<String, Object> out = answer(answer);
                ctx.setNodeOutput(node.id(), out);
                return ok(answer.text(), out);
            } catch (TeamError.PolicyDenied | TeamError.Forbidden e) {
                return policy("TEAM_POLICY_DENIED", e.getMessage());
            } catch (TeamError.Invalid | TeamError.NotFound | TeamError.Disabled e) {
                return policy("TEAM_REJECTED", e.getMessage());
            } catch (TeamError.Conflict e) {
                return retry("TEAM_CONFLICT", e.getMessage());
            } catch (RuntimeException e) {
                return retry("TEAM_FAILED", "team delegation failed: " + e.getMessage());
            }
        }
    }

    private static final class HireHandler extends TeamHandler {

        HireHandler(TeamFacade team) {
            super(team);
        }

        @Override
        public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 WorkflowContext ctx, String input, NodeCallContext call) {
            try {
                Map<String, Object> args = args(node, input);
                TeamId teamId = teamId(args);
                HireProposal proposal = new HireProposal(
                        String.valueOf(args.getOrDefault("name", "")),
                        String.valueOf(args.getOrDefault("role", "")),
                        String.valueOf(args.getOrDefault("instructions", "")),
                        String.valueOf(args.getOrDefault("model", "auto")),
                        strings(args.get("tools")),
                        String.valueOf(args.getOrDefault("reason", "")),
                        map(args.get("evidence")));
                HireDecision decision = team.proposeHire(teamId, proposal, call.principal());
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("hire_id", decision.hireId().value());
                out.put("accepted", decision.accepted());
                out.put("team_id", decision.teamId().value());
                out.put("agent_ids", decision.createdAgentIds().stream().map(AgentId::value).toList());
                ctx.setNodeOutput(node.id(), out);
                return decision.accepted()
                        ? ok("hire accepted", out)
                        : new NodeResult("hire proposed", out, null, NodeResult.Status.PAUSED,
                                decision.hireId().value(), "", de.augmentia.oc.engine.core.model.TokenCount.zero(),
                                GlobalStatus.AWAITING_APPROVAL, null, "");
            } catch (TeamError.PolicyDenied | TeamError.Forbidden e) {
                return policy("TEAM_POLICY_DENIED", e.getMessage());
            } catch (TeamError.Invalid | TeamError.NotFound | TeamError.Disabled e) {
                return policy("TEAM_REJECTED", e.getMessage());
            } catch (TeamError.Conflict e) {
                return retry("TEAM_CONFLICT", e.getMessage());
            } catch (RuntimeException e) {
                return retry("TEAM_FAILED", "team hire failed: " + e.getMessage());
            }
        }

        private static List<String> strings(Object value) {
            if (!(value instanceof List<?> list)) return List.of();
            List<String> out = new ArrayList<>();
            for (Object item : list) out.add(String.valueOf(item));
            return List.copyOf(out);
        }

        private static Map<String, Object> map(Object value) {
            if (!(value instanceof Map<?, ?> map)) return Map.of();
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                out.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return out;
        }
    }

    private static Map<String, Object> answer(TeamAnswer answer) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", answer.text());
        out.put("contributors", answer.contributors().stream().map(AgentId::value).toList());
        out.put("input_tokens", answer.inputTokens());
        out.put("output_tokens", answer.outputTokens());
        out.put("meta", answer.meta());
        return out;
    }
}
