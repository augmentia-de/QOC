package de.augmentia.oc.engine.runtime.tool.mcp;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;

import java.util.Map;

/** One resource-changed notification from an MCP server. */
public record McpResourceUpdate(String server, String uri) {

    public McpResourceUpdate {
        if (server == null) server = "";
        if (uri == null) uri = "";
    }

    /** Live-event payload for the host event bus. */
    public String toJson() {
        return Json.encode(JsonValue.of(Map.of(
                "_type", JsonValue.of("McpResourceUpdated"),
                "server", JsonValue.of(server),
                "uri", JsonValue.of(uri))));
    }
}
