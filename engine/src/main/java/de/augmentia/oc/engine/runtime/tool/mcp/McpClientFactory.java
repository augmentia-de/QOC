package de.augmentia.oc.engine.runtime.tool.mcp;

/**
 * Creates the MCP client for one configured server. The default internal
 * factory lives in {@link McpServerManager}; hosts can supply an alternative
 * backend (for example the LangChain4j MCP client) without touching the
 * registry, permission or tool-registration path.
 */
@FunctionalInterface
public interface McpClientFactory {

    /** Returns a client for the server, or {@code null} when the backend cannot serve it. */
    McpClient create(McpServerConfig config);
}
