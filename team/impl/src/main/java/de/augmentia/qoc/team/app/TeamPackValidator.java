package de.augmentia.qoc.team.app;

import de.augmentia.qoc.team.domain.TeamPack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates a parsed pack. A pack carries only content: forbidden authority
 * keys, secrets, size limits and slot consistency are rejected here, before
 * anything is persisted.
 */
final class TeamPackValidator {

    static final int MAX_AGENTS = 6;
    static final int MAX_ROUTINES = 10;
    static final int MAX_ASKS = 10;

    /** Keys that grant or redirect authority: never accepted from a pack. */
    private static final Set<String> FORBIDDEN = Set.of(
            "permissions", "permission", "approval", "approvals", "approvalmode",
            "tools", "toolallow", "tooldeny", "allowedtools", "disallowedtools",
            "mcpservers", "mcp", "mcpserver",
            "provider", "providerurl", "baseurl", "apikey", "auth", "security",
            "credentials", "env", "headers", "sandbox", "executionmode", "devmode",
            "policy", "hiring", "routing", "roles", "rolesallowed");

    private final Set<String> allowedModels;

    TeamPackValidator() {
        this(Set.of("auto"));
    }

    TeamPackValidator(Set<String> allowedModels) {
        this.allowedModels = allowedModels == null || allowedModels.isEmpty()
                ? Set.of("auto") : Set.copyOf(allowedModels);
    }

    ValidationResult validate(TeamPack pack) {
        ValidationResult out = new ValidationResult();
        if (pack == null) {
            out.error("pack is missing");
            return out;
        }
        if (pack.raw() != null) walkKeys(pack.raw(), "", out);
        checkKeys(pack.raw(), TeamPack.ALLOWED_KEYS, "", out);
        if (pack.raw() instanceof Map<?, ?> raw) {
            strictObjects(raw.get("agents"), TeamPack.ALLOWED_AGENT_KEYS, "agents", out);
            strictObjects(raw.get("skills"), TeamPack.ALLOWED_SKILL_KEYS, "skills", out);
            strictObjects(raw.get("routines"), TeamPack.ALLOWED_ROUTINE_KEYS, "routines", out);
            strictObjects(raw.get("asks"), TeamPack.ALLOWED_ASK_KEYS, "asks", out);
        }
        if (pack.agents().isEmpty() || pack.agents().size() > MAX_AGENTS) {
            out.error("a pack has 1 to " + MAX_AGENTS + " agents");
        }
        long leads = pack.agents().stream().filter(TeamPack.PackAgent::lead).count();
        if (leads != 1) out.error("exactly one agent must be the lead");
        Set<String> slots = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (TeamPack.PackAgent agent : pack.agents()) {
            if (!slots.add(agent.slot().toLowerCase(Locale.ROOT))) {
                out.error("duplicate agent slot: " + agent.slot());
            }
            if (!names.add(agent.name().toLowerCase(Locale.ROOT))) {
                out.error("duplicate agent name: " + agent.name());
            }
            if (!allowedModels.contains(agent.model())) {
                out.error("model not allowed for agent " + agent.slot() + ": " + agent.model());
            }
            scan(agent.persona(), "agent " + agent.slot() + " persona", out);
            scan(agent.soul(), "agent " + agent.slot() + " soul", out);
            scan(agent.role(), "agent " + agent.slot() + " role", out);
        }
        if (pack.routines().size() > MAX_ROUTINES) out.error("more than " + MAX_ROUTINES + " routines");
        if (pack.asks().size() > MAX_ASKS) out.error("more than " + MAX_ASKS + " asks");
        for (TeamPack.PackSkill skill : pack.skills()) {
            if (!skill.owner().isBlank() && !slots.contains(skill.owner().toLowerCase(Locale.ROOT))) {
                out.error("skill owner is not a pack slot: " + skill.owner());
            }
            scan(skill.description(), "skill " + skill.name(), out);
            scan(skill.body(), "skill " + skill.name(), out);
        }
        for (TeamPack.PackRoutine routine : pack.routines()) {
            if (!routine.owner().isBlank() && !slots.contains(routine.owner().toLowerCase(Locale.ROOT))) {
                out.error("routine owner is not a pack slot: " + routine.owner());
            }
            scan(routine.prompt(), "routine " + routine.name(), out);
        }
        Set<String> askIds = new HashSet<>();
        for (TeamPack.PackAsk ask : pack.asks()) {
            if (!askIds.add(ask.id())) out.error("duplicate ask id: " + ask.id());
        }
        scan(pack.instructions(), "pack instructions", out);
        scan(pack.description(), "pack description", out);
        return out;
    }

    private void strictObjects(Object value, Set<String> allowed, String path, ValidationResult out) {
        if (!(value instanceof List<?> list)) return;
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (item instanceof Map<?, ?> map) {
                for (Object key : map.keySet()) {
                    if (!allowed.contains(String.valueOf(key))) {
                        out.error("unknown pack field at " + path + "[" + i + "]: " + key);
                    }
                }
            }
        }
    }

    private void checkKeys(Object node, Set<String> allowed, String path, ValidationResult out) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (!allowed.contains(key)) {
                    out.error("unknown pack field at " + path + ": " + key);
                }
            }
        }
    }

    private void walkKeys(Object node, String path, ValidationResult out) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                String normalized = TeamPack.normalizeKey(key);
                if (FORBIDDEN.contains(normalized)) {
                    out.error("forbidden authority key at " + path + ": " + key);
                }
                walkKeys(entry.getValue(), path + "/" + key, out);
            }
        } else if (node instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) walkKeys(list.get(i), path + "[" + i + "]", out);
        } else if (node instanceof String text) {
            // Text fields are scanned at their typed locations; nested unknown
            // structures are rejected by the key checks above.
            if (path.endsWith("/body") || path.endsWith("/persona") || path.endsWith("/soul")) return;
            scan(text, path, out);
        }
    }

    private void scan(String text, String where, ValidationResult out) {
        if (SecretScan.hasSecret(text)) {
            out.error(where + " has what looks like a key, token or password");
        }
    }

    /** Simple final class instead of a record with a cast on a mutable list. */
    static final class ValidationResult {
        private final List<String> errors = new ArrayList<>();

        void error(String message) {
            errors.add(message);
        }

        List<String> errors() {
            return List.copyOf(errors);
        }

        boolean ok() {
            return errors.isEmpty();
        }
    }
}
