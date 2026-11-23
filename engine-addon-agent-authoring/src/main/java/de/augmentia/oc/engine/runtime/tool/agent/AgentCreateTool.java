package de.augmentia.oc.engine.runtime.tool.agent;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.runtime.tool.JsonArgs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** {@code agent_create}: defines a new agent at runtime so it can be used as a subagent. */
public final class AgentCreateTool {

    private AgentCreateTool() {}

    public static ToolDefinition definition(AgentAuthoringPort port) {
        if (port == null) return null;
        Schema input = Schema.obj(Map.of(
                "name", Schema.str(),
                "system", Schema.opt(Schema.str()),
                "mode", Schema.opt(Schema.str()),
                "hidden", Schema.opt(Schema.bool()),
                "maxSteps", Schema.opt(Schema.num()),
                "toolAllow", Schema.opt(Schema.arr(Schema.str())),
                "toolDeny", Schema.opt(Schema.arr(Schema.str())),
                "skills", Schema.opt(Schema.obj(Map.of(), true)),
                "persistent", Schema.opt(Schema.str())));
        return new ToolDefinition(new ToolName("agent_create"),
                "Define a new agent at runtime (available as a subagent afterwards)",
                input, Option.none(),
                (value, context) -> execute(port, value), null);
    }

    private static ToolOutcome execute(AgentAuthoringPort port, JsonValue value) {
        try {
            String name = JsonArgs.requiredString(value, "name");
            String system = JsonArgs.string(value, "system");
            String mode = JsonArgs.string(value, "mode");
            if (mode == null || mode.isBlank()) mode = "subagent";
            boolean hidden = JsonArgs.boolOr(value, "hidden", true);
            int maxSteps = (int) JsonArgs.longOr(value, "maxSteps", 0L);
            List<String> allow = stringList(JsonArgs.field(value, "toolAllow"));
            if (allow.isEmpty()) allow = List.of("*");
            List<String> deny = stringList(JsonArgs.field(value, "toolDeny"));
            String persistent = JsonArgs.string(value, "persistent");
            if (persistent == null || persistent.isBlank()) persistent = "NONE";

            AgentAuthoringPort.AgentSkills skills = parseSkills(JsonArgs.field(value, "skills"));

            port.define(new AgentAuthoringPort.AgentDefinition(
                    name, system, hidden, mode, maxSteps, allow, deny, skills));

            // Persist to disk if requested
            String persistMode = persistent.trim().toUpperCase();
            if (!"NONE".equals(persistMode)) {
                String markdown = buildMarkdown(name, system, mode, hidden, maxSteps, allow, deny, skills);
                port.persist(name, markdown, persistMode);
            }

            return new ToolOutcome.Ok(new ToolResult(Option.none(),
                    List.of(new ToolContent.TextItem("created agent: " + name
                            + ("NONE".equals(persistMode) ? " (in-memory)" : " (persisted: " + persistMode + ")"))),
                    Map.of("agent", name, "persistent", persistMode)));
        } catch (IllegalArgumentException e) {
            return new ToolOutcome.Failed(
                    new SessionError.ToolExecutionError("agent_create", e.getMessage()),
                    Map.of());
        } catch (RuntimeException e) {
            return new ToolOutcome.Failed(
                    new SessionError.ToolExecutionError("agent_create", e.getMessage()),
                    Map.of());
        }
    }

    private static String buildMarkdown(String name, String system, String mode, boolean hidden,
                                       int maxSteps, List<String> allow, List<String> deny,
                                       AgentAuthoringPort.AgentSkills skills) {
        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("name: ").append(name).append("\n");
        sb.append("mode: ").append(mode).append("\n");
        sb.append("hidden: ").append(hidden).append("\n");
        if (maxSteps > 0) sb.append("steps: ").append(maxSteps).append("\n");
        sb.append("toolAllow: ").append(allow).append("\n");
        sb.append("toolDeny: ").append(deny).append("\n");
        sb.append("mcpServers: ['*']\n");
        sb.append("permissions:\n");
        sb.append("  - action: '*'\n    resource: '*'\n    effect: allow\n");
        if (skills != null) {
            sb.append("skills:\n");
            sb.append("  allow: ").append(skills.allow()).append("\n");
            sb.append("  deny: ").append(skills.deny()).append("\n");
        }
        sb.append("---\n\n");
        if (system != null && !system.isBlank()) {
            sb.append(system).append("\n");
        }
        return sb.toString();
    }

    private static List<String> stringList(JsonValue value) {
        if (!(value instanceof JsonValue.Arr a)) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonValue item : a.values()) {
            if (item instanceof JsonValue.Str s) out.add(s.value());
        }
        return out;
    }

    private static AgentAuthoringPort.AgentSkills parseSkills(JsonValue value) {
        if (!(value instanceof JsonValue.Obj obj)) return null;
        Map<String, JsonValue> v = obj.values();
        boolean enabled = bool(v, "enabled", true);
        List<String> allow = stringList(v, "allow");
        List<String> deny = stringList(v, "deny");
        int max = (int) longVal(v, "max", 0);
        String prompt = string(v, "prompt");
        if (prompt == null || prompt.isBlank()) prompt = "top-k";
        return new AgentAuthoringPort.AgentSkills(enabled, allow, deny, max, prompt);
    }

    private static boolean bool(Map<String, JsonValue> v, String key, boolean d) {
        JsonValue val = v.get(key);
        return val instanceof JsonValue.Bool b ? b.value() : d;
    }
    private static String string(Map<String, JsonValue> v, String key) {
        JsonValue val = v.get(key);
        return val instanceof JsonValue.Str s ? s.value() : null;
    }
    private static List<String> stringList(Map<String, JsonValue> v, String key) {
        JsonValue val = v.get(key);
        if (!(val instanceof JsonValue.Arr a)) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonValue item : a.values()) {
            if (item instanceof JsonValue.Str s) out.add(s.value());
        }
        return out;
    }
    private static long longVal(Map<String, JsonValue> v, String key, long d) {
        JsonValue val = v.get(key);
        return val instanceof JsonValue.Num n ? n.value().longValue() : d;
    }
}
