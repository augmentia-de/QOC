package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.McpServerPersistence;

import de.augmentia.oc.engine.core.port.world.HttpTransport;
import de.augmentia.oc.engine.core.port.world.ProcessRunner;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.store.CredentialStore;
import de.augmentia.oc.engine.runtime.tool.mcp.McpResourceTools;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerConfig;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import org.jboss.logging.Logger;

import java.util.List;
import java.util.Map;

/**
 * Owns MCP server discovery and A2A tool registration. Extracted from
 * {@link Engine} as part of H6.
 */
public final class McpRegistry {

    private static final Logger LOG = Logger.getLogger(McpRegistry.class.getName());

    private final McpServerManager mcp;
    private final Option<CredentialStore> credentials;
    private final java.util.function.Consumer<
            de.augmentia.oc.engine.runtime.tool.mcp.McpResourceUpdate> resourceUpdates;

    public McpRegistry(ToolRegistry registry, HttpTransport http,
                       ProcessRunner processRunner,
                       Option<CredentialStore> credentialStore) {
        this(registry, http, processRunner, credentialStore, "internal");
    }

    public McpRegistry(ToolRegistry registry, HttpTransport http,
                       ProcessRunner processRunner,
                       Option<CredentialStore> credentialStore,
                       String clientMode) {
        this(registry, http, processRunner, credentialStore, clientMode, null);
    }

    public McpRegistry(ToolRegistry registry, HttpTransport http,
                       ProcessRunner processRunner,
                       Option<CredentialStore> credentialStore,
                       String clientMode,
                       java.util.function.Consumer<
                               de.augmentia.oc.engine.runtime.tool.mcp.McpResourceUpdate> resourceUpdates) {
        this.credentials = credentialStore == null ? Option.none() : credentialStore;
        this.resourceUpdates = resourceUpdates == null ? update -> { } : resourceUpdates;
        this.mcp = new McpServerManager(registry, http, processRunner, credentialStore,
                clientFactory(clientMode, credentialStore, this.resourceUpdates));
        this.mcp.onResourceUpdates(this.resourceUpdates);
    }

    /**
     * Selects the MCP backend: {@code internal} keeps QOC's stdio/HTTP clients,
     * {@code langchain4j} uses the LC MCP client behind the same QOC port.
     * Unknown values fail fast instead of silently falling back.
     */
    private static de.augmentia.oc.engine.runtime.tool.mcp.McpClientFactory clientFactory(
            String clientMode, Option<CredentialStore> credentialStore,
            java.util.function.Consumer<
                    de.augmentia.oc.engine.runtime.tool.mcp.McpResourceUpdate> resourceUpdates) {
        String mode = clientMode == null ? "internal" : clientMode.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (mode) {
            case "internal" -> null;
            case "langchain4j" -> new de.augmentia.oc.engine.adapter.langchain4j.mcp.LangChain4jMcpClientFactory(
                    server -> authHeaders(server, credentialStore), resourceUpdates);
            default -> throw new IllegalStateException("unknown engine.mcp.client value: " + clientMode);
        };
    }

    /** Mirrors the internal client: the active credential of {@code mcp:<server>} becomes a bearer token. */
    private static Map<String, String> authHeaders(String server, Option<CredentialStore> credentialStore) {
        if (credentialStore == null || credentialStore.isEmpty()) return Map.of();
        for (de.augmentia.oc.engine.core.model.Credential credential
                : credentialStore.orElseThrow().saved("mcp:" + server)) {
            if (credential.active() && credential.secret().isPresent()) {
                return Map.of("Authorization", "Bearer " + credential.secret().orElseThrow());
            }
        }
        return Map.of();
    }

    public void setup(ToolRegistry registry, EngineConfig config,
                      A2AConfig a2aConfig) {
        for (McpServerConfig server : config.mcpServers()) {
            // Support relative URLs (auto-port): "/api/test/mcp" -> "http://localhost:<port>/api/test/mcp"
            McpServerConfig resolved = resolveRelativeUrl(server);
            mcp.add(resolved);
        }
        // Load persisted runtime-registered servers (from previous UI registrations).
        for (McpServerConfig server : McpServerPersistence.load()) {
            if (!mcp.serverNames().contains(server.name())) {
                try {
                    mcp.add(resolveRelativeUrl(server));
                } catch (RuntimeException e) {
                    LOG.warnf("Failed to load persisted MCP server '%s': %s", server.name(), e.getMessage());
                }
            }
        }
        registry.register(McpResourceTools.list(mcp));
        registry.register(McpResourceTools.read(mcp));
        try {
            List<de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.A2AEndpoint> endpoints =
                    a2aConfig == null ? List.of()
                            : a2aConfig.endpoints().stream().map(this::withCredentialHeaders).toList();
            de.augmentia.oc.engine.runtime.tool.a2a.A2AAgentCardCache cards =
                    a2aConfig == null ? null : a2aConfig.cards();
            for (de.augmentia.oc.engine.core.contract.tool.ToolDefinition a2aTool :
                    de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.load(endpoints, cards)) {
                registry.register(a2aTool);
            }
        } catch (RuntimeException e) {
            LOG.warnf("A2A tool registration failed: %s", e.getMessage());
        }
    }

    /**
     * Adds a bearer header from the credential store ({@code a2a:<id>}) when the
     * endpoint configuration has no Authorization header.
     */
    private de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.A2AEndpoint withCredentialHeaders(
            de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.A2AEndpoint endpoint) {
        if (endpoint == null || endpoint.headers().containsKey("Authorization")) return endpoint;
        String token = bearerFor("a2a:" + endpoint.id());
        if (token == null) return endpoint;
        Map<String, String> headers = new java.util.LinkedHashMap<>(endpoint.headers());
        headers.put("Authorization", "Bearer " + token);
        return new de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.A2AEndpoint(
                endpoint.id(), endpoint.url(), endpoint.enabled(), endpoint.toolName(), headers,
                endpoint.allowedHosts(), endpoint.allowedIps(), endpoint.tlsRequired());
    }

    private String bearerFor(String integrationId) {
        if (credentials == null || credentials.isEmpty()) return null;
        for (de.augmentia.oc.engine.core.model.Credential credential
                : credentials.orElseThrow().saved(integrationId)) {
            if (credential.active() && credential.secret().isPresent()) {
                return credential.secret().orElseThrow();
            }
        }
        return null;
    }

    /** Resolves relative MCP server URLs to absolute using the runtime port. */    private static McpServerConfig resolveRelativeUrl(McpServerConfig server) {
        if (server instanceof McpServerConfig.Remote r && r.url() != null && r.url().startsWith("/")) {
            String port = System.getProperty("quarkus.http.port", "8080");
            String url = "http://localhost:" + port + r.url();
            return new McpServerConfig.Remote(r.name(), url, r.headers(), r.oauth(),
                    r.disabled(), r.codemode(), r.startupTimeoutMs(), r.catalogTimeoutMs(), r.executionTimeoutMs());
        }
        return server;
    }

    public McpServerManager manager() {
        return mcp;
    }

    public List<String> serverNames() {
        return mcp.serverNames();
    }

    public String status(String name) {
        return mcp.status(name).name();
    }

    public String error(String name) {
        return mcp.error(name);
    }

    public String authorizationUrl(String name, String clientId, String redirectUri) {
        String effectiveClient = clientId == null || clientId.isBlank() ? "opencode" : clientId;
        String effectiveRedirect = redirectUri == null || redirectUri.isBlank()
                ? "http://127.0.0.1:8080/api/mcp/" + name + "/callback"
                : redirectUri;
        return mcp.client(name) instanceof de.augmentia.oc.engine.runtime.tool.mcp.McpDiscoveryClient discovery
                ? discovery.authorizationUrl(effectiveClient, effectiveRedirect, "state-" + System.currentTimeMillis())
                : null;
    }

    public void authenticate(String name, String code, String redirectUri, String clientId, String clientSecret) {
        String effectiveClient = clientId == null || clientId.isBlank() ? "opencode" : clientId;
        String effectiveRedirect = redirectUri == null || redirectUri.isBlank()
                ? "http://127.0.0.1:8080/api/mcp/" + name + "/callback"
                : redirectUri;
        mcp.authenticate(name, code, effectiveRedirect, effectiveClient,
                clientSecret == null ? "" : clientSecret);
        mcp.reload(name);
    }
}
