package de.augmentia.oc.engine.runtime.tool.mcp;

import java.util.List;

/** MCP prompts (server-provided reusable prompt templates). */
public final class McpPrompt {

    public record Prompt(String name, String description, List<Argument> arguments) {
        public Prompt {
            if (name == null) name = "";
            if (description == null) description = "";
            arguments = arguments == null ? List.of() : List.copyOf(arguments);
        }
    }

    public record Argument(String name, String description, boolean required) {
        public Argument {
            if (name == null) name = "";
            if (description == null) description = "";
        }
    }

    private McpPrompt() {
    }
}
