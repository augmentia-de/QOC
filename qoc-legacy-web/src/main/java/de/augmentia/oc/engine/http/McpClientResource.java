package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.McpServerPersistence;

import de.augmentia.oc.engine.runtime.tool.mcp.McpRegistrar;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerConfig;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerStatus;

import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Path("/api/mcp-client")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class McpClientResource {

    @Inject
    Engine engine;

    @Inject
    SessionAccessGuard accessGuard;

    @ConfigProperty(name = "engine.mcp.client.enabled", defaultValue = "false")
    boolean clientEnabled;

    @ConfigProperty(name = "engine.mcp.client.allowed-commands")
    java.util.Optional<String> allowedCommands;

    private McpServerManager manager() {
        return engine.mcp().manager();
    }

    private Response requireAdmin() {
        if (accessGuard != null && !accessGuard.isAdmin()) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(Map.of("_tag", "Forbidden", "message", "admin role required"))
                    .build();
        }
        return null;
    }

    private Response requireEnabled() {
        if (!clientEnabled) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    .entity(Map.of("error", "MCP client management is disabled"))
                    .build();
        }
        return null;
    }

    private boolean allowedLocalCommand(List<String> command) {
        if (command == null || command.isEmpty()) return false;
        String first = java.nio.file.Path.of(command.getFirst()).getFileName().toString().toLowerCase();
        if (first.equals("sh") || first.equals("bash") || first.equals("zsh")
                || first.equals("cmd") || first.equals("cmd.exe") || first.equals("powershell")) {
            return false;
        }
        String configured = allowedCommands == null ? "" : allowedCommands.orElse("").trim();
        if (configured.isEmpty()) return false;
        for (String entry : configured.split(",")) {
            String allowed = entry.trim().toLowerCase();
            if (!allowed.isEmpty() && (allowed.equals(first) || allowed.equals("*"))) return true;
        }
        return false;
    }

    private static String validateRemoteUrl(String url) {
        if (url == null || url.isBlank()) return "url required";
        try {
            java.net.URI uri = java.net.URI.create(url.trim());
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return "url must use http or https";
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) return "url must contain a host";
            String h = host.toLowerCase(java.util.Locale.ROOT);
            if (h.equals("localhost") || h.equals("metadata") || h.equals("metadata.google.internal")
                    || h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.")
                    || h.startsWith("169.254.") || h.startsWith("0.") || h.equals("::1")
                    || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) {
                return "destination is not allowed";
            }
            if (h.startsWith("172.")) {
                String[] parts = h.split("\\.");
                if (parts.length > 1) {
                    try {
                        int second = Integer.parseInt(parts[1]);
                        if (second >= 16 && second <= 31) return "destination is not allowed";
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            try {
                for (java.net.InetAddress address : java.net.InetAddress.getAllByName(h)) {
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
            } catch (java.net.UnknownHostException e) {
                return "cannot resolve destination host";
            }
            return null;
        } catch (RuntimeException e) {
            return "invalid url";
        }
    }

    @GET
    @Path("/tools")
    public Response listTools() {
        Response denied = requireAdmin();
        if (denied != null) return denied;
        Response disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        List<Map<String, Object>> tools = new ArrayList<>();
        for (String serverName : mgr.serverNames()) {
            if (mgr.status(serverName) != McpServerStatus.CONNECTED) continue;
            for (McpRegistrar.McpToolSpec t : mgr.discovered(serverName)) {
                Map<String, Object> tool = new LinkedHashMap<>();
                tool.put("name", serverName + "/" + t.name());
                tool.put("description", t.description());
                tool.put("source", "mcp:" + serverName);
                tools.add(tool);
            }
        }
        // Built-in tools
        for (String builtin : List.of("read_file", "write_file", "edit_file", "glob", "grep",
                "patch", "shell", "process", "web_fetch", "secure_rest", "firecrawl",
                "todo", "skill", "skill_list")) {
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", builtin);
            tool.put("description", builtin);
            tool.put("source", "builtin");
            tools.add(tool);
        }
        return Response.ok(Map.of("tools", tools)).build();
    }

    @GET
    @Path("/servers")
    public Response listServers() {
        Response denied = requireAdmin();
        if (denied != null) return denied;
        Response disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        List<Map<String, Object>> servers = new ArrayList<>();
        for (String name : mgr.serverNames()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", name);
            s.put("status", mgr.status(name).name());
            s.put("toolCount", mgr.discovered(name).size());
            s.put("error", mgr.error(name));
            servers.add(s);
        }
        return Response.ok(Map.of("servers", servers)).build();
    }

    @GET
    @Path("/servers/{name}/tools")
    public Response serverTools(@PathParam("name") String name) {
        Response denied = requireAdmin();
        if (denied != null) return denied;
        Response disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        List<McpRegistrar.McpToolSpec> tools = mgr.discovered(name);
        List<Map<String, Object>> result = new ArrayList<>();
        for (McpRegistrar.McpToolSpec t : tools) {
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("name", t.name());
            tool.put("description", t.description());
            tool.put("inputSchema", t.inputSchema());
            result.add(tool);
        }
        return Response.ok(Map.of("server", name, "tools", result)).build();
    }

    @POST
    @Path("/servers/{name}/reload")
    public Response reloadServer(@PathParam("name") String name) {
        Response denied = requireAdmin();
        if (denied != null) return denied;
        Response disabled = requireEnabled();
        if (disabled != null) return disabled;
        McpServerManager mgr = manager();
        mgr.reload(name);
        return Response.ok(Map.of(
                "server", name,
                "status", mgr.status(name).name(),
                "tools", mgr.discovered(name).size()
        )).build();
    }

    @POST
    @Path("/servers")
    public Response addServer(Map<String, Object> body) {
        Response denied = requireAdmin();
        if (denied != null) return denied;
        Response disabled = requireEnabled();
        if (disabled != null) return disabled;
        if (body == null) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "body required")).build();
        }
        String name = String.valueOf(body.getOrDefault("name", ""));
        if (name.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "name required")).build();
        }
        String type = String.valueOf(body.getOrDefault("type", "remote"));
        McpServerConfig config;
        if ("local".equalsIgnoreCase(type)) {
            Object cmdObj = body.get("command");
            List<String> command = new ArrayList<>();
            if (cmdObj instanceof List<?> list) {
                for (Object o : list) command.add(String.valueOf(o));
            }
            if (!allowedLocalCommand(command)) {
                return Response.status(Response.Status.FORBIDDEN)
                        .entity(Map.of("error", "local MCP command is not allowed"))
                        .build();
            }
            config = new McpServerConfig.Local(name, command, "", Map.of(), false, false, 0, 0, 0);
        } else {
            String url = String.valueOf(body.getOrDefault("url", ""));
            String urlError = validateRemoteUrl(url);
            if (urlError != null) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(Map.of("error", urlError)).build();
            }
            config = new McpServerConfig.Remote(name, url, Map.of(), false, false, false, 0, 0, 0);
        }
        manager().add(config);
        McpServerPersistence.addServer(config);
        McpServerManager mgr = manager();
        return Response.status(Response.Status.CREATED).entity(Map.of(
                "name", name,
                "status", mgr.status(name).name()
        )).build();
    }

    @DELETE
    @Path("/servers/{name}")
    public Response removeServer(@PathParam("name") String name) {
        Response denied = requireAdmin();
        if (denied != null) return denied;
        Response disabled = requireEnabled();
        if (disabled != null) return disabled;
        manager().remove(name);
        McpServerPersistence.removeServer(name);
        return Response.ok(Map.of("deleted", true)).build();
    }
}