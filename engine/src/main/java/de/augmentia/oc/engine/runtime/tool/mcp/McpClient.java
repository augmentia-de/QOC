package de.augmentia.oc.engine.runtime.tool.mcp;

import de.augmentia.oc.engine.core.json.JsonValue;

import java.util.List;

/**
 * One MCP server connection reduced to what QOC needs. This is the
 * consumer-owned port: the internal stdio/HTTP clients and the optional
 * LangChain4j backend both implement it.
 */
public interface McpClient {

    JsonValue call(String toolName, JsonValue arguments);

    default JsonValue call(String toolName, JsonValue arguments, String bearerToken) {
        return call(toolName, arguments);
    }

    default List<McpRegistrar.McpToolSpec> listTools() {
        return List.of();
    }

    default List<McpResource.Resource> listResources() {
        return List.of();
    }

    default List<McpResource.Template> listResourceTemplates() {
        return List.of();
    }

    default List<McpResource.Content> readResource(String uri) {
        return List.of();
    }

    default List<McpPrompt.Prompt> listPrompts() {
        return List.of();
    }

    default void subscribe(String uri) {
    }

    default void unsubscribe(String uri) {
    }

    /**
     * Registers a listener for resource-changed notifications. Backends that
     * can only wire the callback at construction time (LangChain4j) are wired
     * by their factory instead; the default is a no-op.
     */
    default void onResourceUpdated(java.util.function.Consumer<String> listener) {
    }

    /** Releases the underlying transport; the default client owns no resources. */
    default void close() {
    }
}
