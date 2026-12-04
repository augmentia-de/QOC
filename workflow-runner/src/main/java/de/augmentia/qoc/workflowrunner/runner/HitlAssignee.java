package de.augmentia.qoc.workflowrunner.runner;

import java.util.List;
import java.util.Locale;

/**
 * Assignee policy for HITL tasks.
 *
 * <p>Supported values:</p>
 * <ul>
 *   <li>{@code human}, {@code any}, {@code *}, empty – everyone with run access</li>
 *   <li>{@code role:admin} – member of the given role</li>
 *   <li>{@code user:alice} or {@code alice} – the named user</li>
 * </ul>
 * Administrators always pass.
 */
public final class HitlAssignee {

    private HitlAssignee() {
    }

    public static boolean allowed(String assignee, String user, List<String> roles) {
        String value = assignee == null ? "" : assignee.trim();
        if (value.isEmpty() || value.equalsIgnoreCase("human")
                || value.equalsIgnoreCase("any") || value.equals("*")
                || value.equalsIgnoreCase("operator")) {
            return true;
        }
        List<String> effectiveRoles = roles == null ? List.of() : roles;
        if (effectiveRoles.stream().anyMatch(role -> role != null && role.equalsIgnoreCase("admin"))) {
            return true;
        }
        if (user == null || user.isBlank()) return false;
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("role:")) {
            String role = value.substring("role:".length()).trim();
            return effectiveRoles.stream().anyMatch(candidate ->
                    candidate != null && candidate.equalsIgnoreCase(role));
        }
        if (lower.startsWith("user:")) {
            return value.substring("user:".length()).trim().equals(user);
        }
        return value.equals(user);
    }
}
