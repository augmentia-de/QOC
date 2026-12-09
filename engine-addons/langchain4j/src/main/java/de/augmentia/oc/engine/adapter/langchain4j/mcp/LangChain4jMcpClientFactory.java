package de.augmentia.oc.engine.adapter.langchain4j.mcp;

import de.augmentia.oc.engine.runtime.tool.mcp.McpClient;
import de.augmentia.oc.engine.runtime.tool.mcp.McpClientFactory;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerConfig;

import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.transport.McpTransport;
import dev.langchain4j.mcp.client.transport.http.StreamableHttpMcpTransport;
import dev.langchain4j.mcp.client.transport.stdio.StdioMcpTransport;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Creates LangChain4j MCP clients for QOC server configurations.
 *
 * <p>Static server headers come from the configuration; additional headers
 * (for example a bearer token from QOC's credential store) are supplied by the
 * host through {@code headersForServer}. The QOC server manager, permission
 * filter and tool registration remain unchanged.</p>
 */
public final class LangChain4jMcpClientFactory implements McpClientFactory {

    private final Function<String, Map<String, String>> headersForServer;
    private final java.util.function.Consumer<de.augmentia.oc.engine.runtime.tool.mcp.McpResourceUpdate> resourceUpdates;

    public LangChain4jMcpClientFactory() {
        this(server -> Map.of(), null);
    }

    public LangChain4jMcpClientFactory(Function<String, Map<String, String>> headersForServer) {
        this(headersForServer, null);
    }

    public LangChain4jMcpClientFactory(Function<String, Map<String, String>> headersForServer,
                                       java.util.function.Consumer<de.augmentia.oc.engine.runtime.tool.mcp.McpResourceUpdate> resourceUpdates) {
        this.headersForServer = headersForServer == null ? server -> Map.of() : headersForServer;
        this.resourceUpdates = resourceUpdates;
    }

    @Override
    public McpClient create(McpServerConfig config) {
        if (config == null) return null;
        return switch (config) {
            case McpServerConfig.Local local -> {
                if (local.command().isEmpty()) yield null;
                McpTransport transport = StdioMcpTransport.builder()
                        .command(local.command())
                        .environment(local.environment())
                        .logEvents(false)
                        .build();
                yield new LangChain4jMcpClient(local.name(), DefaultMcpClient.builder()
                        .key(local.name())
                        .transport(transport)
                        .initializationTimeout(Duration.ofMillis(local.startupTimeoutMs()))
                        .toolExecutionTimeout(Duration.ofMillis(local.executionTimeoutMs()))
                        .onResourceUpdated((client, uri) -> forward(local.name(), uri))
                        .build());
            }
            case McpServerConfig.Remote remote -> {
                Map<String, String> headers = new LinkedHashMap<>(remote.headers());
                Map<String, String> extra = headersForServer.apply(remote.name());
                if (extra != null) headers.putAll(extra);
                McpTransport transport = StreamableHttpMcpTransport.builder()
                        .url(remote.url())
                        .customHeaders(headers)
                        .timeout(Duration.ofMillis(remote.executionTimeoutMs()))
                        .logRequests(false)
                        .logResponses(false)
                        .build();
                yield new LangChain4jMcpClient(remote.name(), DefaultMcpClient.builder()
                        .key(remote.name())
                        .transport(transport)
                        .initializationTimeout(Duration.ofMillis(remote.startupTimeoutMs()))
                        .toolExecutionTimeout(Duration.ofMillis(remote.executionTimeoutMs()))
                        .onResourceUpdated((client, uri) -> forward(remote.name(), uri))
                        .build());
            }
        };
    }

    private void forward(String server, String uri) {
        if (resourceUpdates != null) {
            resourceUpdates.accept(new de.augmentia.oc.engine.runtime.tool.mcp.McpResourceUpdate(server, uri));
        }
    }
}
