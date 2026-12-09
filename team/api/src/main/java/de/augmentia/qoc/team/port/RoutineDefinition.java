package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;

/** One routine to create. The host must create it disabled. */
public record RoutineDefinition(AgentId owner, String name, String cron, String prompt, boolean enabled) {
    public RoutineDefinition {
        if (owner == null) throw new IllegalArgumentException("owner must not be null");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (cron == null) cron = "";
        if (prompt == null) prompt = "";
        if (enabled) throw new IllegalArgumentException("pack routines must be created disabled");
    }
}
