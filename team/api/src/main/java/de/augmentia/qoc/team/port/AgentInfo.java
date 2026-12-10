package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;

import java.util.List;

/** Read model of an agent as the team module sees it. */
public record AgentInfo(AgentId id, String name, String role, List<String> tools,
                        boolean persistent, String prompt) {
    public AgentInfo {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        if (name == null) name = "";
        if (role == null) role = "";
        tools = tools == null ? List.of() : List.copyOf(tools);
        if (prompt == null) prompt = "";
    }

    public AgentInfo(AgentId id, String name, String role, List<String> tools, boolean persistent) {
        this(id, name, role, tools, persistent, "");
    }
}
