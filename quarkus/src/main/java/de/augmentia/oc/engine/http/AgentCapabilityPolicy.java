package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.Rule;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Capability intersection for agents created by the team module.
 *
 * <p>An agent never becomes more powerful than its creator: tools are
 * intersected with the caller's tool claim, permissions are parsed from the
 * caller's permission claim, and roles are limited to the caller's roles. A
 * host without claims yields an agent with no extra tools or permissions,
 * which is the safe default.</p>
 */
@ApplicationScoped
public class AgentCapabilityPolicy {

    private static final Set<String> TEAM_OWNER_ROLES =
            Set.of("admin", "qoc-admin", "owner", "team-owner");

    public List<String> clampTools(List<String> requested, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        if (who.isAdmin()) {
            return requested == null || requested.isEmpty() ? List.of() : List.copyOf(requested);
        }
        List<String> allowed = claimList(who, "tools");
        if (requested == null || requested.isEmpty()) return List.copyOf(allowed);
        List<String> out = new ArrayList<>();
        for (String tool : requested) {
            if (allowed.contains("*") || allowed.contains(tool)) out.add(tool);
        }
        return List.copyOf(out);
    }

    /** Effective rules of the caller; an empty list means host defaults. */
    public List<Rule> clampPermissions(Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        Object raw = who.claims().get("permissions");
        if (!(raw instanceof List<?> list)) return List.of();
        List<Rule> rules = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) continue;
            String action = text(map.get("action"));
            String resource = text(map.get("resource"));
            String effect = text(map.get("effect"));
            if (action.isBlank() || resource.isBlank() || effect.isBlank()) continue;
            try {
                rules.add(new Rule(action, resource, Effect.valueOf(effect.toUpperCase(java.util.Locale.ROOT))));
            } catch (IllegalArgumentException ignored) {
                // An unknown effect is dropped instead of widened.
            }
        }
        return List.copyOf(rules);
    }

    public List<String> rolesFor(Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        if (who.isAdmin()) return List.of("*");
        return who.roles().isEmpty() ? List.of() : List.copyOf(who.roles());
    }

    public boolean mayCreateTeam(ProjectId project, Principal principal) {
        if (project == null) return false;
        Principal who = principal == null ? Principal.anonymous() : principal;
        for (String role : who.roles()) {
            if (TEAM_OWNER_ROLES.contains(role.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        Object claim = who.claims().get("team_owner");
        return claim instanceof Boolean b && b;
    }

    public boolean mayRemove(Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        if (who.isAdmin() || "system".equalsIgnoreCase(who.id())) return true;
        for (String role : who.roles()) {
            String normalized = role.toLowerCase(java.util.Locale.ROOT);
            if ("owner".equals(normalized) || "team-owner".equals(normalized)) return true;
        }
        return false;
    }

    private static List<String> claimList(Principal principal, String key) {
        Object raw = principal.claims().get(key);
        if (!(raw instanceof List<?> list)) return List.of();
        Set<String> out = new LinkedHashSet<>();
        for (Object item : list) {
            if (item != null && !String.valueOf(item).isBlank()) out.add(String.valueOf(item));
        }
        return List.copyOf(out);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
