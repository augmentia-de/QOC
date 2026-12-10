package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.json.JsonSchema;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.AgentAccess;
import de.augmentia.oc.engine.http.AgentMarkdownLoader;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.EngineConfig;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.http.security.AuthMode;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import de.augmentia.oc.engine.http.security.SecurityConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Native port of the Quarkus {@code McpServerResource}: the MCP server that
 * exposes {@code qoc_run_agent} (and the admin-only inline variant) plus the
 * OAuth endpoint stubs.
 */
@RestController
@RequestMapping("/mcp")
public class McpServerController {

    private static final Logger LOG = Logger.getLogger(McpServerController.class.getName());

    private final Engine engine;
    private final boolean enabled;
    private final boolean oauthEnabled;
    private final SecurityConfig securityConfig;
    private final PrincipalContext principalContext;
    private final SessionAccessGuard accessGuard;

    public McpServerController(Engine engine,
            @Value("${engine.mcp.server.enabled:true}") boolean enabled,
            @Value("${engine.mcp.server.oauth.enabled:false}") boolean oauthEnabled,
            SecurityConfig securityConfig, PrincipalContext principalContext,
            SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.enabled = enabled;
        this.oauthEnabled = oauthEnabled;
        this.securityConfig = securityConfig;
        this.principalContext = principalContext;
        this.accessGuard = accessGuard;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> handle(@RequestBody(required = false) Map<String, Object> request) {
        if (!enabled) {
            return ResponseEntity.status(503).body(Map.of("error", "MCP server is disabled"));
        }
        if (oauthRequired()) {
            if (principalContext == null || principalContext.get() == null
                    || "anonymous".equals(principalContext.get().id())) {
                LOG.log(Level.WARNING, "security.mcp_unauthorized");
                return ResponseEntity.status(401)
                        .header("WWW-Authenticate", "Bearer")
                        .body(Map.of("error", "unauthorized"));
            }
        }
        Object id = request == null ? null : request.get("id");
        String method = request == null ? null : String.valueOf(request.get("method"));
        if (engine.isRegistryMode() && "tools/call".equals(method)) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("code", -32001);
            error.put("message", "execution is disabled in registry role");
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0");
            response.put("id", id);
            response.put("error", error);
            return ResponseEntity.status(503).body(response);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> params = request == null || !(request.get("params") instanceof Map)
                ? Map.of() : (Map<String, Object>) request.get("params");
        try {
            Map<String, Object> result = switch (method == null ? "" : method) {
                case "initialize" -> initialize();
                case "tools/list" -> toolsList();
                case "tools/call" -> toolsCall(params);
                default -> throw new IllegalArgumentException("unknown method: " + method);
            };
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0");
            response.put("id", id);
            response.put("result", result);
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("code", -32000);
            error.put("message", e.getMessage() == null ? "MCP error" : e.getMessage());
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0");
            response.put("id", id);
            response.put("error", error);
            return ResponseEntity.ok(response);
        }
    }

    private boolean oauthRequired() {
        return oauthEnabled || (securityConfig != null && securityConfig.mode() == AuthMode.MCP_OAUTH);
    }

    private Map<String, Object> initialize() {
        Map<String, Object> serverInfo = new LinkedHashMap<>();
        serverInfo.put("name", "qoc");
        serverInfo.put("version", "1.0.0");
        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("tools", Map.of());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", "2024-11-05");
        result.put("capabilities", capabilities);
        result.put("serverInfo", serverInfo);
        return result;
    }

    private Map<String, Object> toolsList() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("agent", Map.of("type", "string", "description", "Agent name or id"));
        properties.put("prompt", Map.of("type", "string", "description", "Task prompt"));
        properties.put("workspace", Map.of("type", "string", "description", "Optional workspace subdirectory"));
        properties.put("timeoutSeconds", Map.of("type", "integer", "description", "Optional timeout"));
        properties.put("sessionMode", Map.of("type", "string", "enum", List.of("new", "reuse"),
                "description", "Create a new session or reuse an existing one"));
        properties.put("sessionId", Map.of("type", "string", "description", "Existing session id for reuse"));
        properties.put("structuredOutput", Map.of("type", "object", "description",
                "Optional JSON schema for structured output"));
        properties.put("maxSteps", Map.of("type", "integer", "description", "Optional step limit"));
        properties.put("mode", Map.of("type", "string", "enum", List.of("workspace", "ephemeral"),
                "description", "Execution mode: workspace (persistent) or ephemeral (one-shot, cleaned up)"));
        properties.put("retain", Map.of("type", "boolean",
                "description", "Keep an ephemeral session after completion for inspection"));
        schema.put("properties", properties);
        schema.put("required", List.of("prompt"));

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("name", "qoc_run_agent");
        tool.put("description", "Run a QOC agent task and return its result.");
        tool.put("inputSchema", schema);

        Map<String, Object> configSchema = new LinkedHashMap<>(schema);
        Map<String, Object> configProperties = new LinkedHashMap<>(properties);
        configProperties.put("agentConfig", Map.of("type", "string",
                "description", "Agent definition (Markdown with frontmatter) or JSON object"));
        configSchema.put("properties", configProperties);
        configSchema.put("required", List.of("agentConfig", "prompt"));

        Map<String, Object> configTool = new LinkedHashMap<>();
        configTool.put("name", "qoc_run_agent_with_config");
        configTool.put("description", "Run a stateless QOC subagent with an inline agent configuration. "
                + "The agent is created temporarily, the prompt is executed, and the agent is deleted afterwards.");
        configTool.put("inputSchema", configSchema);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tools", List.of(tool, configTool));
        return result;
    }

    @GetMapping("/authorize")
    public ResponseEntity<Map<String, Object>> authorize() {
        if (!oauthRequired()) {
            return ResponseEntity.status(503).body(Map.of("error", "OAuth is disabled"));
        }
        return ResponseEntity.status(501)
                .body(Map.of("error", "OAuth authorization is not implemented yet"));
    }

    @GetMapping("/callback")
    public ResponseEntity<Map<String, Object>> callback(@RequestParam(required = false) String code,
            @RequestParam(required = false) String state) {
        if (!oauthRequired()) {
            return ResponseEntity.status(503).body(Map.of("error", "OAuth is disabled"));
        }
        return ResponseEntity.status(501).body(Map.of("error", "OAuth callback is not implemented yet"));
    }

    private Map<String, Object> toolsCall(Map<String, Object> params) {
        String name = String.valueOf(params.getOrDefault("name", ""));
        if (!"qoc_run_agent".equals(name) && !"qoc_run_agent_with_config".equals(name)) {
            throw new IllegalArgumentException("unknown tool: " + name);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> arguments = params.get("arguments") instanceof Map
                ? (Map<String, Object>) params.get("arguments") : Map.of();

        String prompt = stringArg(arguments, "prompt", null);
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("prompt is required");
        }
        String user = "opencode";
        if (principalContext != null && principalContext.get() != null) {
            String id = principalContext.get().id();
            if (id != null && !id.isBlank() && !"anonymous".equals(id)) {
                user = id;
            }
        }

        String tempAgentName = null;
        String transientAgentName = null;
        boolean agentCreated = false;
        if ("qoc_run_agent_with_config".equals(name)) {
            if (accessGuard != null && !accessGuard.isAdmin()) {
                throw new IllegalArgumentException("admin role required for inline agent configuration");
            }
            Object agentConfig = arguments.get("agentConfig");
            if (agentConfig == null) {
                throw new IllegalArgumentException("agentConfig is required");
            }
            String configText = agentConfig instanceof String text ? text : String.valueOf(agentConfig);
            if (configText.isBlank()) {
                throw new IllegalArgumentException("agentConfig must not be blank");
            }
            if (configText.length() > 65536) {
                throw new IllegalArgumentException("agentConfig exceeds maximum size (64 KiB)");
            }
            tempAgentName = "mcp-tmp-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            EngineConfig.AgentConfig config = AgentMarkdownLoader.parseContent(configText, tempAgentName);
            if (config == null) {
                throw new IllegalArgumentException(
                        "agentConfig must be a Markdown agent definition with frontmatter");
            }
            if (!AgentAccess.allowed(config, currentRoles())) {
                throw new IllegalArgumentException("agent not allowed: inline configuration");
            }
            engine.defineTransientAgent(tempAgentName, config, null);
            transientAgentName = tempAgentName;
            agentCreated = true;
        }

        String agent = stringArg(arguments, "agent", null);
        if ("qoc_run_agent".equals(name) && agent != null && !agent.isBlank()
                && engine.isServerlessMode() && !engine.hasAgent(agent)) {
            String callerToken = principalContext != null && principalContext.get() != null
                    ? principalContext.get().accessToken() : null;
            Map<String, Object> fetched = engine.fetchAgentConfig(agent, callerToken);
            if (fetched == null) {
                throw new IllegalArgumentException("agent not available: " + agent);
            }
            engine.defineTransientAgent(agent, fetched);
            transientAgentName = agent;
            agentCreated = true;
        }

        if (tempAgentName != null) {
            agent = tempAgentName;
        }
        if (agent != null && !agent.isBlank() && !agentAllowed(agent)) {
            if (transientAgentName != null) {
                try {
                    engine.removeTransientAgent(transientAgentName);
                } catch (RuntimeException ignored) {
                    // best effort
                }
                transientAgentName = null;
            }
            throw new IllegalArgumentException("agent not allowed: " + agent);
        }
        String sessionId = stringArg(arguments, "sessionId", null);
        String sessionMode = stringArg(arguments, "sessionMode", "new");
        Object structuredSchema = arguments.get("structuredOutput");
        String mode = stringArg(arguments, "mode", "workspace");
        boolean retain = boolArg(arguments, "retain", false);

        SessionId session;
        Engine.PromptResult promptResult = null;
        boolean agentDeleted = false;
        try {
            if ("reuse".equalsIgnoreCase(sessionMode) && sessionId != null && !sessionId.isBlank()) {
                session = SessionId.parse(sessionId);
                engine.session(session).ifPresent(info -> {
                    String existing = engine.agentName(info.agent());
                    if (!agentAllowed(existing)) {
                        throw new IllegalArgumentException("agent not allowed: " + existing);
                    }
                });
            } else {
                session = engine.createSession(agent, user, mode, retain, currentRoles());
            }

            Option<Schema> responseSchema = Option.none();
            if (structuredSchema instanceof Map) {
                Result<Schema> parsed = JsonSchema.parse(JsonValues.fromJava(structuredSchema));
                if (parsed instanceof Result.Err<Schema> error) {
                    throw new IllegalArgumentException("invalid structuredOutput at " + error.error().path()
                            + ": " + error.error().message());
                }
                responseSchema = Option.some(parsed.valueOrNull());
            }
            promptResult = engine.prompt(session, prompt, responseSchema);
        } finally {
            if (transientAgentName != null) {
                try {
                    engine.removeTransientAgent(transientAgentName);
                    agentDeleted = true;
                } catch (RuntimeException ignored) {
                    // best effort
                }
            }
        }
        if (promptResult == null) {
            throw new IllegalStateException("prompt did not produce a result");
        }

        Map<String, Object> contentItem = new LinkedHashMap<>();
        contentItem.put("type", "text");
        contentItem.put("text", promptResult.text());

        Map<String, Object> toolResult = new LinkedHashMap<>();
        toolResult.put("content", List.of(contentItem));
        toolResult.put("isError", false);
        promptResult.structured()
                .map(JsonValues::toJava)
                .map(value -> (Map<String, Object>) value)
                .ifPresent(value -> toolResult.put("structuredContent", value));

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sessionId", session.value());
        meta.put("finish", promptResult.finish());
        meta.put("inputTokens", promptResult.inputTokens());
        meta.put("outputTokens", promptResult.outputTokens());
        meta.put("agentCreated", agentCreated);
        meta.put("agentDeleted", agentDeleted);
        toolResult.put("_meta", meta);
        return toolResult;
    }

    private List<String> currentRoles() {
        if (principalContext == null) return List.of();
        var principal = principalContext.get();
        if (principal == null || principal.roles() == null) return List.of();
        return principal.roles();
    }

    private boolean agentAllowed(String name) {
        return engine.agentAllowed(name, currentRoles());
    }

    private static String stringArg(Map<String, Object> args, String key, String defaultValue) {
        Object value = args.get(key);
        return value == null ? defaultValue : String.valueOf(value);
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean defaultValue) {
        Object value = args.get(key);
        if (value == null) return defaultValue;
        if (value instanceof Boolean bool) return bool;
        return Boolean.parseBoolean(String.valueOf(value));
    }
}
