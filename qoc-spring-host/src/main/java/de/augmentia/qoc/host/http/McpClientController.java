package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.adapter.sql.McpServerPersistence;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.runtime.tool.mcp.McpRegistrar;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerConfig;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Native port of the Quarkus {@code McpClientResource}: MCP client management
 * (tools, servers, reload, add/remove) behind admin role and an enable flag.
 */
@RestController
@RequestMapping("/api/mcp-client")
public class McpClientController {

    private static final String BUILTINS = "read_file,write_file,edit_file,glob,grep,patch,shell,"
            + "process,web_fetch,secure_rest,firecrawl,todo,skill,skill_list";

    private final Engine engine;
    private final SessionAccessGuard accessGuard;
    private final boolean clientEnabled;
    private final String allowedCommands;

    public McpClientController(Engine engine, SessionAccessGuard accessGuard,
            @Value("${engine.mcp.client.enabled:false}") boolean clientEnabled,
            @Value("${engine.mcp.client.allowed-commands:}") String allowedCommands) {
        this.engine = engine;
        this.accessGuard = accessGuard;
        this.clientEnabled = clientEnabled;
        this.allowedCommands = allowedCommands;
    }

    private McpServerManager manager() {
        return engine.mcp().manager();
    }

    private ResponseEntity<Object> requireAdmin() {
        if (accessGuard != null && !accessGuard.isAdmin()) {
            return ResponseEntity.status(403).body(Map.of(
                    "_tag", "Forbidden", "message", "admin role required"));
        }
        return null;
    }

    private ResponseEntity<Object> requireEnabled() {
        if (!clientEnabled) {
            return ResponseEntity.status(503).body(Map.of(
                    "error", "MCP client management is disabled"));
        }
        return null;
    }

    private boolean allowedLocalCommand(List<String> command) {
        if (command == null || command.isEmpty()) return false;
        String first = Path.of(command.getFirst()).getFileName().toString().toLowerCase(Locale.ROOT);
        if (first.equals("sh") || first.equals("bash") || first.equals("zsh")
                || first.equals("cmd") || first.equals("cmd.exe") || first.equals("powershell")) {
            return false;
        }
        String configured = allowedCommands == null ? "" : allowedCommands.trim();
        if (configured.isEmpty()) return false;
        for (String entry : configured.split(",")) {
            String allowed = entry.trim().toLowerCase(Locale.ROOT);
            if (!allowed.isEmpty() && (allowed.equals(first) || allowed.equals("*"))) return true;
        }
        return false;
    }

    static String validateRemoteUrl(String url) {
        if (url == null || url.isBlank()) return "url required";
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return "url must use http or https";
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) return "url must contain a host";
            String normalized = host.toLowerCase(Locale.ROOT);
            if (normalized.equals("localhost") || normalized.equals("metadata")
                    || normalized.equals("metadata.google.internal")
                    || normalized.startsWith("127.") || normalized.startsWith("10.")
                    || normalized.startsWith("192.168.") || normalized.startsWith("169.254.")
                    || normalized.startsWith("0.") || normalized.equals("::1")
                    || normalized.startsWith("fe80:") || normalized.startsWith("fc")
                    || normalized.startsWith("fd")) {
                return "destination is not allowed";
            }
            if (normalized.startsWith("172.")) {
                String[] parts = normalized.split("\\.");
                if (parts.length > 1) {
                    try {
                        int second = Integer.parseInt(parts[1]);
                        if (second >= 16 && second <= 31) return "destination is not allowed";
                    } catch (NumberFormatException ignored) {
                        // not a numeric second octet
                    }
                }
            }
            try {
                for (InetAddress address : InetAddress.getAllByName(normalized)) {
                    if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                            || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                            || address.isMulticastAddress()) {
                        return "destination is not allowed";
                    }
                    byte[] bytes = address.getAddress();
                    if (bytes != null && bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc) {
                        return "destination is not allowed";
                    }
                }
            } catch (UnknownHostException e) {
                return "cannot resolve destination host";
            }
            return null;
        } catch (RuntimeException e) {
            return "invalid url";
        }
    }

    @GetMapping("/tools")
    public ResponseEntity<Object> listTools() {
        ResponseEntity<Object> denied = requireAdmin();
        if (denied != null) return denied;
        ResponseEntity<Object> disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        List<Map<String, Object>> tools = new ArrayList<>();
        for (String serverName : mgr.serverNames()) {
            if (mgr.status(serverName) != McpServerStatus.CONNECTED) continue;
            for (McpRegistrar.McpToolSpec spec : mgr.discovered(serverName)) {
                Map<String, Object> tool = new LinkedHashMap<>();
                tool.put("name", serverName + "/" + spec.name());
                tool.put("description", spec.description());
                tool.put("source", "mcp:" + serverName);
                tools.add(tool);
            }
        }
        for (String builtin : BUILTINS.split(",")) {
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", builtin);
            tool.put("description", builtin);
            tool.put("source", "builtin");
            tools.add(tool);
        }
        return ResponseEntity.ok(Map.of("tools", tools));
    }

    @GetMapping("/servers")
    public ResponseEntity<Object> listServers() {
        ResponseEntity<Object> denied = requireAdmin();
        if (denied != null) return denied;
        ResponseEntity<Object> disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        List<Map<String, Object>> servers = new ArrayList<>();
        for (String name : mgr.serverNames()) {
            Map<String, Object> server = new LinkedHashMap<>();
            server.put("name", name);
            server.put("status", mgr.status(name).name());
            server.put("toolCount", mgr.discovered(name).size());
            server.put("error", mgr.error(name));
            servers.add(server);
        }
        return ResponseEntity.ok(Map.of("servers", servers));
    }

    @GetMapping("/servers/{name}/tools")
    public ResponseEntity<Object> serverTools(@PathVariable String name) {
        ResponseEntity<Object> denied = requireAdmin();
        if (denied != null) return denied;
        ResponseEntity<Object> disabled = requireEnabled();
        if (disabled != null) return disabled;
        List<Map<String, Object>> result = new ArrayList<>();
        for (McpRegistrar.McpToolSpec spec : manager().discovered(name)) {
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", spec.name());
            tool.put("description", spec.description());
            tool.put("inputSchema", spec.inputSchema());
            result.add(tool);
        }
        return ResponseEntity.ok(Map.of("server", name, "tools", result));
    }

    @PostMapping("/servers/{name}/reload")
    public ResponseEntity<Object> reloadServer(@PathVariable String name) {
        ResponseEntity<Object> denied = requireAdmin();
        if (denied != null) return denied;
        ResponseEntity<Object> disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        mgr.reload(name);
        return ResponseEntity.ok(Map.of(
                "server", name,
                "status", mgr.status(name).name(),
                "tools", mgr.discovered(name).size()));
    }

    @PostMapping("/servers")
    public ResponseEntity<Object> addServer(@RequestBody(required = false) Map<String, Object> body) {
        ResponseEntity<Object> denied = requireAdmin();
        if (denied != null) return denied;
        ResponseEntity<Object> disabled = requireEnabled();
        if (disabled != null) return disabled;
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "body required"));
        }
        String name = String.valueOf(body.getOrDefault("name", ""));
        if (name.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "name required"));
        }
        String type = String.valueOf(body.getOrDefault("type", "remote"));
        McpServerConfig config;
        if ("local".equalsIgnoreCase(type)) {
            List<String> command = new ArrayList<>();
            if (body.get("command") instanceof List<?> list) {
                for (Object item : list) command.add(String.valueOf(item));
            }
            if (!allowedLocalCommand(command)) {
                return ResponseEntity.status(403).body(Map.of("error", "local MCP command is not allowed"));
            }
            config = new McpServerConfig.Local(name, command, "", Map.of(), false, false, 0, 0, 0);
        } else {
            String url = String.valueOf(body.getOrDefault("url", ""));
            String urlError = validateRemoteUrl(url);
            if (urlError != null) {
                return ResponseEntity.badRequest().body(Map.of("error", urlError));
            }
            config = new McpServerConfig.Remote(name, url, Map.of(), false, false, false, 0, 0, 0);
        }
        manager().add(config);
        McpServerPersistence.addServer(config);
        McpServerManager mgr = manager();
        return ResponseEntity.status(201).body(Map.of("name", name, "status", mgr.status(name).name()));
    }

    @DeleteMapping("/servers/{name}")
    public ResponseEntity<Object> removeServer(@PathVariable String name) {
        ResponseEntity<Object> denied = requireAdmin();
        if (denied != null) return denied;
        ResponseEntity<Object> disabled = requireEnabled();
        if (disabled != null) return disabled;
        manager().remove(name);
        McpServerPersistence.removeServer(name);
        return ResponseEntity.ok(Map.of("deleted", true));
    }
}
