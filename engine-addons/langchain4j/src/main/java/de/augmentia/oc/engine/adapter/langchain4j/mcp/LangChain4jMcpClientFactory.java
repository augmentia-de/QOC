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

    public LangChain4jMcpClientFactory() {
        this(server -> Map.of());
    }

    public LangChain4jMcpClientFactory(Function<String, Map<String, String>> headersForServer) {
        this.headersForServer = headersForServer == null ? server -> Map.of() : headersForServer;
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
                        .build());
            }
        };
    }
}
