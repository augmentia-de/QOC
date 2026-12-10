package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.http.Engine;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Native port of the Quarkus {@code McpResource}: MCP server names, status and
 * the OAuth authorize/callback flow.
 */
@RestController
@RequestMapping("/api")
public class McpController {

    private final Engine engine;

    public McpController(Engine engine) {
        this.engine = engine;
    }

    @GetMapping("/mcp")
    public Map<String, Object> mcpServers() {
        return Map.of("data", engine.mcpServerNames());
    }

    @GetMapping("/mcp/{server}/status")
    public Map<String, Object> mcpStatus(@PathVariable String server) {
        String error = engine.mcpError(server);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", engine.mcpStatus(server));
        if (error != null && !error.isBlank()) body.put("error", error);
        return body;
    }

    @GetMapping("/mcp/{server}/authorize")
    public ResponseEntity<Map<String, Object>> mcpAuthorize(@PathVariable String server,
            @RequestParam(required = false) String clientId,
            @RequestParam(required = false) String redirectUri) {
        try {
            String url = engine.mcpAuthorizationUrl(server, clientId, redirectUri);
            if (url == null) {
                return ResponseEntity.badRequest()
                        .body(Map.of("error", "server is not a remote discovery client"));
            }
            return ResponseEntity.ok(Map.of("url", url));
        } catch (RuntimeException e) {
            return ResponseEntity.status(500).body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @GetMapping("/mcp/{server}/callback")
    public ResponseEntity<Map<String, Object>> mcpCallback(@PathVariable String server,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String redirectUri,
            @RequestParam(required = false) String clientId,
            @RequestHeader(name = "X-MCP-Client-Secret", required = false) String clientSecret) {
        if (code == null || code.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "code is required"));
        }
        try {
            engine.mcpAuthenticate(server, code, redirectUri, clientId, clientSecret);
            return ResponseEntity.ok(Map.of("status", "connected"));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }
}
