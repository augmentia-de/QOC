package de.augmentia.qoc.team.domain;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parsed team pack manifest.
 *
 * <p>A pack carries only content: agents, skills, routines, asks and text. It
 * can never carry authority (tools, permissions, MCP servers, providers,
 * approvals, policy). The raw manifest is kept for the forbidden-key walk.</p>
 */
public record TeamPack(
        String schemaVersion,
        String id,
        String version,
        String label,
        String description,
        String instructions,
        List<PackAgent> agents,
        List<PackSkill> skills,
        List<PackRoutine> routines,
        List<PackAsk> asks,
        String workspaceHint,
        List<String> firstPrompts,
        Object raw
) {
    public TeamPack {
        if (schemaVersion == null) schemaVersion = "1";
        if (id == null || id.isBlank()) throw new IllegalArgumentException("pack id must not be blank");
        if (version == null) version = "";
        if (label == null) label = id;
        if (description == null) description = "";
        if (instructions == null) instructions = "";
        agents = agents == null ? List.of() : List.copyOf(agents);
        skills = skills == null ? List.of() : List.copyOf(skills);
        routines = routines == null ? List.of() : List.copyOf(routines);
        asks = asks == null ? List.of() : List.copyOf(asks);
        if (workspaceHint == null) workspaceHint = "";
        firstPrompts = firstPrompts == null ? List.of() : List.copyOf(firstPrompts);
    }

    /** Top-level manifest keys a pack may use. */
    public static final Set<String> ALLOWED_KEYS = Set.of(
            "schema_version", "id", "version", "label", "description", "instructions",
            "agents", "skills", "routines", "asks", "workspace_hint", "first_prompts");

    /** Agent object keys a pack may use. */
    public static final Set<String> ALLOWED_AGENT_KEYS = Set.of(
            "slot", "lead", "name", "role", "persona", "soul", "model");

    /** Skill object keys a pack may use. */
    public static final Set<String> ALLOWED_SKILL_KEYS = Set.of("owner", "name", "description", "body");

    /** Routine object keys a pack may use. */
    public static final Set<String> ALLOWED_ROUTINE_KEYS = Set.of("owner", "name", "cron", "prompt");

    /** Ask object keys a pack may use. */
    public static final Set<String> ALLOWED_ASK_KEYS = Set.of("id", "label", "example");

    public static String normalizeKey(String key) {
        return key == null ? "" : key.toLowerCase(Locale.ROOT)
                .replace("-", "").replace("_", "").replace(" ", "");
    }

    /** One agent slot of the pack. */
    public record PackAgent(String slot, boolean lead, String name, String role,
                            String persona, String soul, String model) {
        public PackAgent {
            if (slot == null || slot.isBlank()) throw new IllegalArgumentException("agent slot must not be blank");
            if (name == null || name.isBlank()) name = slot;
            if (role == null) role = "";
            if (persona == null) persona = "";
            if (soul == null) soul = "";
            if (model == null || model.isBlank()) model = "auto";
        }
    }

    /** One skill of the pack. */
    public record PackSkill(String owner, String name, String description, String body) {
        public PackSkill {
            if (owner == null) owner = "";
            if (name == null || name.isBlank()) throw new IllegalArgumentException("skill name must not be blank");
            if (description == null) description = "";
            if (body == null) body = "";
        }
    }

    /** One routine of the pack; routines are always created disabled. */
    public record PackRoutine(String owner, String name, String cron, String prompt) {
        public PackRoutine {
            if (owner == null) owner = "";
            if (name == null) name = "";
            if (cron == null) cron = "";
            if (prompt == null) prompt = "";
        }
    }

    /** One question the pack asks the person. */
    public record PackAsk(String id, String label, String example) {
        public PackAsk {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("ask id must not be blank");
            if (label == null) label = "";
            if (example == null) example = "";
        }
    }
}
