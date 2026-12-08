package de.augmentia.qoc.team.api;

import java.util.Set;

/**
 * Team behaviour. The defaults mirror the kwant limits so the logic stays
 * comparable; a host may change them through owner configuration.
 */
public record TeamPolicy(
        String routingMode,          // auto | direct | discuss | delegate
        String hiringMode,           // ask | auto
        int autoHireCapPerDay,        // kwant: 3
        int maxDiscussionTurns,       // kwant: 5
        int maxTurnsPerAgent,         // kwant: 2
        int maxDelegationsPerRequest  // kwant: 64
) {
    public static TeamPolicy defaults() {
        return new TeamPolicy("auto", "ask", 3, 5, 2, 64);
    }

    public TeamPolicy {
        if (routingMode == null || routingMode.isBlank()) routingMode = "auto";
        if (!Set.of("auto", "direct", "discuss", "delegate").contains(routingMode)) {
            throw new IllegalArgumentException("unknown routing mode: " + routingMode);
        }
        if (hiringMode == null || hiringMode.isBlank()) hiringMode = "ask";
        if (!Set.of("ask", "auto").contains(hiringMode)) {
            throw new IllegalArgumentException("unknown hiring mode: " + hiringMode);
        }
        if (autoHireCapPerDay < 0) throw new IllegalArgumentException("autoHireCapPerDay must not be negative");
        if (maxDiscussionTurns <= 0) throw new IllegalArgumentException("maxDiscussionTurns must be positive");
        if (maxTurnsPerAgent <= 0) throw new IllegalArgumentException("maxTurnsPerAgent must be positive");
        if (maxDelegationsPerRequest <= 0) throw new IllegalArgumentException("maxDelegationsPerRequest must be positive");
    }
}
