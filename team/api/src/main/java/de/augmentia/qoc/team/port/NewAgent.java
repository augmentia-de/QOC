package de.augmentia.qoc.team.port;

import java.util.List;

/**
 * Request to create one agent.
 *
 * @param allowedTools tools the agent would like; the host clamps them to the
 *                     caller's capabilities
 * @param persistent   {@code true} stores the agent globally (needs approval),
 *                     {@code false} keeps it session-local
 */
public record NewAgent(String name, String role, String persona, String soul,
                       String model, List<String> allowedTools, boolean persistent) {
    public NewAgent {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("agent name must not be blank");
        if (role == null) role = "";
        if (persona == null) persona = "";
        if (soul == null) soul = "";
        if (model == null || model.isBlank()) model = "auto";
        allowedTools = allowedTools == null ? List.of() : List.copyOf(allowedTools);
    }
}
