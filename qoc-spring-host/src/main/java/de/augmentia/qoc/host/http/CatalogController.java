package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.IntegrationDto;
import de.augmentia.oc.engine.http.ProviderDto;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code CatalogResource}: tool, A2A, skill, model,
 * provider, integration, credential and workspace endpoints.
 */
@RestController
@RequestMapping("/api")
public class CatalogController {

    private final Engine engine;
    private final SessionAccessGuard accessGuard;

    public CatalogController(Engine engine, SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/tool")
    public Map<String, Object> tools() {
        return Map.of("location", engine.location(), "data", engine.availableTools());
    }

    @GetMapping("/a2a")
    public Map<String, Object> a2aTools() {
        return Map.of("location", engine.location(), "data", engine.a2aToolNames());
    }

    @GetMapping("/skill")
    public Map<String, Object> skills(@RequestParam(defaultValue = "false") boolean all) {
        return Map.of("location", engine.location(), "data", engine.skills(all));
    }

    @GetMapping("/model")
    public Map<String, Object> models() {
        return Map.of("location", engine.location(), "data", List.of(engine.model()));
    }

    @GetMapping("/provider")
    public Map<String, Object> providers() {
        Engine.ConfigDto config = engine.config();
        return Map.of("location", engine.location(), "data",
                List.of(new ProviderDto(config.provider(), config.provider(), true)));
    }

    @GetMapping("/integration")
    public Map<String, Object> integrations() {
        Engine.ConfigDto config = engine.config();
        return Map.of("location", engine.location(), "data",
                List.of(new IntegrationDto(config.provider(), config.provider(), true)));
    }

    @GetMapping("/credential")
    public Map<String, Object> credentials() {
        return Map.of("data", List.of());
    }

    @PostMapping("/workspace")
    public ResponseEntity<Map<String, Object>> reloadWorkspace(
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = "X-QOC-User", required = false) String user) {
        if (accessGuard == null || !accessGuard.isAdmin()) {
            return ResponseEntity.status(403)
                    .body(Map.of("_tag", "Forbidden", "message", "requires role: admin"));
        }
        String normalizedUser = accessGuard.resolveUser(user);
        if (normalizedUser == null || normalizedUser.isBlank()) {
            normalizedUser = "anonymous";
        }
        boolean isAdmin = accessGuard.isAdmin();
        if (body == null || body.get("path") == null || String.valueOf(body.get("path")).isBlank()) {
            return badRequest("path must not be blank");
        }
        boolean create = Boolean.TRUE.equals(body.get("create"));
        String path = String.valueOf(body.get("path")).trim();
        try {
            Path target = Path.of(path);
            if (create && !Files.exists(target)) {
                Files.createDirectories(target);
            }
            engine.reloadWorkspace(path, normalizedUser, isAdmin);
            return ResponseEntity.ok(Map.of("status", "reloaded",
                    "workspace", engine.config().workspace()));
        } catch (IllegalArgumentException | java.io.IOException e) {
            return badRequest(e.getMessage() == null ? "invalid workspace" : e.getMessage());
        }
    }

    @GetMapping("/workspace")
    public Map<String, Object> workspace(@RequestHeader(value = "X-QOC-User", required = false) String user) {
        String workspace = engine.config().workspace();
        String userWorkspace = workspace;
        String effectiveUser = accessGuard.resolveUser(user);
        if (effectiveUser != null && !effectiveUser.isBlank()
                && !"opencode".equalsIgnoreCase(effectiveUser)
                && !"anonymous".equalsIgnoreCase(effectiveUser)
                && !"local".equalsIgnoreCase(effectiveUser)) {
            Path base = engine.workspaceBase() != null ? engine.workspaceBase() : Path.of(workspace);
            Path candidate = base.resolve("user-ws").resolve(effectiveUser).normalize();
            if (candidate.startsWith(base) && Files.isDirectory(candidate)) {
                userWorkspace = candidate.toString();
            }
        }
        return Map.of("location", engine.location(), "workspace", workspace,
                "userWorkspace", userWorkspace);
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }
}
