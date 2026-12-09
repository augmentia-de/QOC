package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;

/** One skill to create. Skills are always created enabled. */
public record SkillDefinition(AgentId owner, String name, String description, String body) {
    public SkillDefinition {
        if (owner == null) throw new IllegalArgumentException("owner must not be null");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (description == null) description = "";
        if (body == null) body = "";
    }
}
