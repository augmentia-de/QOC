package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.JsonArgs;
import de.augmentia.qoc.team.api.CollaborationHint;
import de.augmentia.qoc.team.api.HireProposal;
import de.augmentia.qoc.team.api.TeamError;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.api.TeamId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Team tools for chat agents. Tools are read/propose only: {@code team_create}
 * stays a person/HTTP decision because it creates agents and spends budget.
 * The principal always comes from the invocation-scoped
 * {@link de.augmentia.oc.engine.core.contract.tool.ToolContext}, never from
 * tool arguments.
 */
public final class TeamTools {

    private static final ObjectMapper JSON = new ObjectMapper();

    private TeamTools() {
    }

    public static List<ToolDefinition> definitions(TeamFacade team, QuarkusToolContext context) {
        if (team == null) return List.of();
        return List.of(list(team), get(team), route(team), proposeHire(team));
    }

    static ToolDefinition list(TeamFacade team) {
        Schema input = Schema.obj(Map.of("project", Schema.str()), true);
        return new ToolDefinition(new ToolName("team_list"),
                "List the teams the caller can see in one project. Returns team ids, names, lead agent ids and member counts. Read-only.",
                input, Option.none(),
                (value, toolContext) -> {
                    try {
                        ProjectId project = ProjectId.parse(JsonArgs.requiredString(value, "project"));
                        var views = team.list(project, toolContext.principal());
                        return new ToolOutcome.Ok(ToolResult.of(json(views)));
                    } catch (TeamError e) {
                        return failed(e);
                    } catch (IllegalArgumentException e) {
                        return new ToolOutcome.InvalidArgument(e.getMessage());
                    }
                }, new ToolOptions(Option.none(), Option.of("team"), true, false));
    }

    static ToolDefinition get(TeamFacade team) {
        Schema input = Schema.obj(Map.of("team_id", Schema.str()), true);
        return new ToolDefinition(new ToolName("team_get"),
                "Read one team by id. Returns the lead, members, policy and creation time. Read-only.",
                input, Option.none(),
                (value, toolContext) -> {
                    try {
                        TeamId id = new TeamId(JsonArgs.requiredString(value, "team_id"));
                        return team.find(id, toolContext.principal())
                                .<ToolOutcome>map(view -> new ToolOutcome.Ok(ToolResult.of(json(view))))
                                .orElseGet(() -> new ToolOutcome.Empty("team not found"));
                    } catch (TeamError e) {
                        return failed(e);
                    } catch (IllegalArgumentException e) {
                        return new ToolOutcome.InvalidArgument(e.getMessage());
                    }
                }, new ToolOptions(Option.none(), Option.of("team"), true, false));
    }

    static ToolDefinition route(TeamFacade team) {
        Schema input = Schema.obj(Map.of("team_id", Schema.str(), "prompt", Schema.str()), true);
        return new ToolDefinition(new ToolName("team_route"),
                "Ask the team router how a prompt should be handled (direct, discussion or delegation) and which agents should answer. Advisory only; it does not run the team.",
                input, Option.none(),
                (value, toolContext) -> {
                    try {
                        TeamId id = new TeamId(JsonArgs.requiredString(value, "team_id"));
                        String prompt = JsonArgs.requiredString(value, "prompt");
                        CollaborationHint hint = team.route(id, prompt, toolContext.principal());
                        return new ToolOutcome.Ok(ToolResult.of(json(hint)));
                    } catch (TeamError e) {
                        return failed(e);
                    } catch (IllegalArgumentException e) {
                        return new ToolOutcome.InvalidArgument(e.getMessage());
                    }
                }, new ToolOptions(Option.none(), Option.of("team"), true, false));
    }

    static ToolDefinition proposeHire(TeamFacade team) {
        Schema evidence = Schema.obj(Map.of(
                "basis", Schema.str(),
                "needs", Schema.opt(Schema.arr(Schema.str())),
                "gap", Schema.opt(Schema.str()),
                "similar_requests", Schema.opt(Schema.arr(Schema.str()))), false);
        Schema input = Schema.obj(Map.of(
                "team_id", Schema.str(),
                "name", Schema.str(),
                "role", Schema.str(),
                "instructions", Schema.str(),
                "model", Schema.opt(Schema.str()),
                "tools", Schema.opt(Schema.arr(Schema.str())),
                "reason", Schema.opt(Schema.str()),
                "evidence", Schema.opt(evidence)), true);
        return new ToolDefinition(new ToolName("team_propose_hire"),
                "Propose one new agent for a team. The proposal is stored and decided by the person (or by the team's auto-hire policy); it never creates an agent by itself.",
                input, Option.none(),
                (value, toolContext) -> {
                    try {
                        TeamId id = new TeamId(JsonArgs.requiredString(value, "team_id"));
                        HireProposal proposal = new HireProposal(
                                JsonArgs.string(value, "name"),
                                JsonArgs.string(value, "role"),
                                JsonArgs.string(value, "instructions"),
                                JsonArgs.string(value, "model"),
                                strings(value, "tools"),
                                JsonArgs.string(value, "reason"),
                                map(value, "evidence"));
                        return new ToolOutcome.Ok(ToolResult.of(json(team.proposeHire(id, proposal, toolContext.principal()))));
                    } catch (TeamError e) {
                        return failed(e);
                    } catch (IllegalArgumentException e) {
                        return new ToolOutcome.InvalidArgument(e.getMessage());
                    }
                }, new ToolOptions(Option.none(), Option.of("team"), true, false));
    }

    private static ToolOutcome failed(TeamError error) {
        return new ToolOutcome.Failed(new SessionError.ToolExecutionError(
                TeamErrors.code(error), error.getMessage() == null ? "" : error.getMessage()));
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("cannot serialize team result", e);
        }
    }

    private static List<String> strings(de.augmentia.oc.engine.core.json.JsonValue value, String key) {
        Object java = de.augmentia.oc.engine.core.json.JsonValues.toJava(
                JsonArgs.field(value, key));
        if (!(java instanceof List<?> list)) return List.of();
        return list.stream().map(String::valueOf).toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(de.augmentia.oc.engine.core.json.JsonValue value, String key) {
        Object java = de.augmentia.oc.engine.core.json.JsonValues.toJava(
                JsonArgs.field(value, key));
        if (!(java instanceof Map<?, ?> source)) return Map.of();
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }
}
