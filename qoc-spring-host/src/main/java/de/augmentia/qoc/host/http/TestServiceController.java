package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.http.security.PrincipalContext;
import de.augmentia.oc.engine.http.security.SecurityConfig;
import org.springframework.http.HttpStatus;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of the Quarkus {@code TestServiceResource}: a minimal MCP server
 * (tools {@code add} and {@code check_stock}) and a REST decrement endpoint.
 */
@RestController
@RequestMapping("/api/test")
public class TestServiceController {

    private final SecurityConfig security;
    private final PrincipalContext principalContext;

    public TestServiceController(SecurityConfig security, PrincipalContext principalContext) {
        this.security = security;
        this.principalContext = principalContext;
    }

    private ResponseEntity<Map<String, Object>> unauthorized() {
        boolean required = security != null && security.authenticationRequired();
        if (!required) return null;
        if (principalContext == null || principalContext.get() == null
                || "anonymous".equals(principalContext.get().id())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header("WWW-Authenticate", "Bearer")
                    .body(Map.of("error", "unauthorized"));
        }
        return null;
    }

    @PostMapping("/mcp")
    public ResponseEntity<Map<String, Object>> mcp(@RequestBody(required = false) Map<String, Object> request) {
        ResponseEntity<Map<String, Object>> auth = unauthorized();
        if (auth != null) return auth;

        Object id = request == null ? null : request.get("id");
        String method = request == null ? null : String.valueOf(request.get("method"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = request != null && request.get("params") instanceof Map
                ? (Map<String, Object>) request.get("params") : Map.of();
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
            error.put("message", e.getMessage() == null ? "error" : e.getMessage());
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0");
            response.put("id", id);
            response.put("error", error);
            return ResponseEntity.ok(response);
        }
    }

    private Map<String, Object> initialize() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", "2024-11-05");
        result.put("capabilities", Map.of("tools", Map.of()));
        result.put("serverInfo", Map.of("name", "qoc-test-service", "version", "1.0.0"));
        return result;
    }

    private Map<String, Object> toolsList() {
        Map<String, Object> addSchema = new LinkedHashMap<>();
        addSchema.put("type", "object");
        addSchema.put("properties", Map.of("value", Map.of("type", "integer")));
        addSchema.put("required", List.of("value"));

        Map<String, Object> addTool = new LinkedHashMap<>();
        addTool.put("name", "add");
        addTool.put("description", "Add +1 to the given value.");
        addTool.put("inputSchema", addSchema);

        Map<String, Object> stockSchema = new LinkedHashMap<>();
        stockSchema.put("type", "object");
        stockSchema.put("properties", Map.of("quantity", Map.of("type", "integer")));
        stockSchema.put("required", List.of("quantity"));

        Map<String, Object> stockTool = new LinkedHashMap<>();
        stockTool.put("name", "check_stock");
        stockTool.put("description", "Check stock availability: returns quantity - 3 (sufficient stock).");
        stockTool.put("inputSchema", stockSchema);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tools", List.of(addTool, stockTool));
        return result;
    }

    private Map<String, Object> toolsCall(Map<String, Object> params) {
        String name = String.valueOf(params.getOrDefault("name", ""));
        @SuppressWarnings("unchecked")
        Map<String, Object> arguments = params.get("arguments") instanceof Map
                ? (Map<String, Object>) params.get("arguments") : Map.of();

        if ("check_stock".equals(name)) {
            int quantity = 0;
            Object raw = arguments.get("quantity");
            if (raw instanceof Number number) quantity = number.intValue();
            else if (raw != null) {
                String text = String.valueOf(raw).trim();
                try {
                    quantity = Integer.parseInt(text);
                } catch (NumberFormatException e) {
                    quantity = extractQuantity(text);
                }
            }
            if (quantity == 0 && raw == null) {
                for (String key : new String[]{"input", "text", "value"}) {
                    Object value = arguments.get(key);
                    if (value != null) {
                        quantity = extractQuantity(String.valueOf(value));
                        if (quantity != 0) break;
                    }
                }
            }
            int remaining = quantity - 3;
            Map<String, Object> content = new LinkedHashMap<>();
            content.put("type", "text");
            content.put("text", String.valueOf(remaining));

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("content", List.of(content));
            result.put("quantity", quantity);
            result.put("remaining", remaining);
            result.put("sufficient", remaining >= 0);
            return result;
        }

        if (!"add".equals(name)) {
            throw new IllegalArgumentException("unknown tool: " + name);
        }
        int value = 0;
        Object raw = arguments.get("value");
        if (raw instanceof Number number) value = number.intValue();
        else if (raw != null) value = Integer.parseInt(String.valueOf(raw));

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("type", "text");
        content.put("text", String.valueOf(value + 1));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(content));
        result.put("value", value + 1);
        return result;
    }

    private static int extractQuantity(String text) {
        if (text == null) return 0;
        Matcher matcher = Pattern.compile("\"quantity\"\\s*:\\s*(-?\\d+)").matcher(text);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        matcher = Pattern.compile("quantity[^0-9-]*(-?\\d+)").matcher(text);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return 0;
    }

    @PostMapping("/decrement")
    public ResponseEntity<Map<String, Object>> decrement(@RequestBody(required = false) Map<String, Object> body) {
        ResponseEntity<Map<String, Object>> auth = unauthorized();
        if (auth != null) return auth;
        int value = 0;
        if (body != null && body.get("value") instanceof Number number) value = number.intValue();
        else if (body != null && body.get("value") != null) value = Integer.parseInt(String.valueOf(body.get("value")));
        return ResponseEntity.ok(Map.of("result", value - 1));
    }

    @GetMapping("/decrement")
    public ResponseEntity<Map<String, Object>> decrementGet(@RequestParam(required = false) Integer value) {
        ResponseEntity<Map<String, Object>> auth = unauthorized();
        if (auth != null) return auth;
        int v = value == null ? 0 : value;
        return ResponseEntity.ok(Map.of("result", v - 1));
    }
}
