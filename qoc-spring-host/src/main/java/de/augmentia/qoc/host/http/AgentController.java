package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.http.AgentCatalogue;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code AgentResource}: list, read, create,
 * update and delete agents (authoring requires admin).
 */
@RestController
@RequestMapping("/api")
public class AgentController {

    private final Engine engine;
    private final SessionAccessGuard accessGuard;

    public AgentController(Engine engine, SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/agent")
    public Map<String, Object> agents() {
        List<AgentCatalogue.AgentDto> visible = engine.agents().stream()
                .filter(agent -> agentAllowed(agent.name()))
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("location", engine.location());
        body.put("data", visible);
        body.put("canAuthor", accessGuard.isAdmin());
        return body;
    }

    @GetMapping("/agent/{name}")
    public ResponseEntity<Map<String, Object>> agent(@PathVariable String name) {
        if (name == null || name.isBlank()) {
            return badRequest("agent name must not be blank");
        }
        if (!agentAllowed(name)) {
            return ResponseEntity.status(403).body(Map.of(
                    "_tag", "Forbidden", "message", "agent not allowed: " + name));
        }
        try {
            String content = engine.agentContent(name);
            JsonValue.Obj agentConfig = engine.agentConfig(name);
            if (content == null && agentConfig == null) {
                return ResponseEntity.status(404).build();
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", name);
            if (content != null) body.put("content", content);
            if (agentConfig != null) body.put("config", JsonValues.toJava(agentConfig));
            String hash = engine.agentHash(name);
            if (hash != null) body.put("hash", hash);
            String updatedAt = engine.agentUpdatedAt(name);
            if (updatedAt != null) body.put("updatedAt", updatedAt);
            return ResponseEntity.ok(body);
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage() == null ? "invalid agent" : e.getMessage());
        }
    }

    @PostMapping("/agent")
    public ResponseEntity<Map<String, Object>> createAgent(@RequestBody(required = false) Map<String, String> body) {
        ResponseEntity<Map<String, Object>> denied = requireAdmin();
        if (denied != null) return denied;
        if (engine.isServerlessMode() || !engine.isAgentAuthoringEnabled()) {
            return authoringDisabled();
        }
        if (body == null || body.get("name") == null || body.get("name").isBlank()
                || body.get("content") == null) {
            return badRequest("name and content must not be blank");
        }
        try {
            engine.createAgent(body.get("name"), body.get("content"));
            return ResponseEntity.ok(Map.of("ok", true, "name", body.get("name")));
        } catch (IllegalArgumentException | java.io.UncheckedIOException e) {
            return badRequest(e.getMessage() == null ? "invalid agent" : e.getMessage());
        }
    }

    @PutMapping("/agent/{name}")
    public ResponseEntity<Map<String, Object>> updateAgent(@PathVariable String name,
            @RequestBody(required = false) Map<String, String> body) {
        ResponseEntity<Map<String, Object>> denied = requireAdmin();
        if (denied != null) return denied;
        if (engine.isServerlessMode() || !engine.isAgentAuthoringEnabled()) {
            return authoringDisabled();
        }
        if (name == null || name.isBlank()) {
            return badRequest("agent name must not be blank");
        }
        if (body == null || body.get("content") == null) {
            return badRequest("content must not be blank");
        }
        try {
            engine.createAgent(name, body.get("content"));
            return ResponseEntity.ok(Map.of("ok", true, "name", name));
        } catch (IllegalArgumentException | java.io.UncheckedIOException e) {
            return badRequest(e.getMessage() == null ? "invalid agent" : e.getMessage());
        }
    }

    @DeleteMapping("/agent/{name}")
    public ResponseEntity<Map<String, Object>> deleteAgent(@PathVariable String name) {
        ResponseEntity<Map<String, Object>> denied = requireAdmin();
        if (denied != null) return denied;
        if (engine.isServerlessMode() || !engine.isAgentAuthoringEnabled()) {
            return authoringDisabled();
        }
        if (name == null || name.isBlank()) {
            return badRequest("agent name must not be blank");
        }
        try {
            engine.deleteAgent(name);
            return ResponseEntity.ok(Map.of("ok", true, "name", name));
        } catch (IllegalArgumentException | java.io.UncheckedIOException e) {
            return badRequest(e.getMessage() == null ? "invalid agent" : e.getMessage());
        }
    }

    private boolean agentAllowed(String name) {
        return engine.agentAllowed(name, accessGuard.currentRoles());
    }

    private ResponseEntity<Map<String, Object>> requireAdmin() {
        if (accessGuard.isAdmin()) return null;
        return ResponseEntity.status(403).body(Map.of(
                "_tag", "Forbidden", "message", "requires role: admin"));
    }

    private static ResponseEntity<Map<String, Object>> authoringDisabled() {
        return ResponseEntity.status(403).body(Map.of("error", "agent authoring is disabled"));
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }
}
