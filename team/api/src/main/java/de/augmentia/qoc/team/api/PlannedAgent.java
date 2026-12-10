package de.augmentia.qoc.team.api;

import java.util.List;

/** One agent the preview would create. */
public record PlannedAgent(String slot, String name, String role, String model, List<String> tools,
                           String prompt) {
    public PlannedAgent {
        if (slot == null) slot = "";
        if (name == null) name = "";
        if (role == null) role = "";
        if (model == null || model.isBlank()) model = "auto";
        tools = tools == null ? List.of() : List.copyOf(tools);
        if (prompt == null) prompt = "";
    }
}
