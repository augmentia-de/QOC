package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.AgentAccess;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.EngineMetrics;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Native port of the Quarkus {@code AdminResource}: health, metrics, audit,
 * projection maintenance, addons/config, LLM trace and open permissions.
 */
@RestController
@RequestMapping("/api")
public class AdminController {

    private static final Logger LOG = Logger.getLogger(AdminController.class.getName());

    private final Engine engine;
    private final PrincipalContext principalContext;
    private final EngineMetrics metrics;
    private final String llmLogPath;

    public AdminController(Engine engine, PrincipalContext principalContext, EngineMetrics metrics,
            @Value("${engine.llm-log.path:./log/llm.log}") String llmLogPath) {
        this.engine = engine;
        this.principalContext = principalContext;
        this.metrics = metrics;
        this.llmLogPath = llmLogPath;
    }

    private List<String> currentRoles() {
        if (principalContext == null) return List.of();
        var principal = principalContext.get();
        if (principal == null || principal.roles() == null) return List.of();
        return principal.roles();
    }

    private boolean hasRole(String role) {
        if (role == null || role.isBlank()) return true;
        return AgentAccess.hasRole(currentRoles(), role);
    }

    private ResponseEntity<Object> requireRole(String role) {
        if (hasRole(role)) return null;
        return ResponseEntity.status(403).body(Map.of(
                "_tag", "Forbidden", "message", "requires role: " + role));
    }

    private static ResponseEntity<Object> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }

    @GetMapping("/admin/ping")
    public ResponseEntity<Object> adminPing() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        var principal = principalContext == null ? null : principalContext.get();
        String id = principal == null ? "anonymous" : principal.id();
        return ResponseEntity.ok(Map.of("status", "ok", "user", id, "message", "admin-only endpoint"));
    }

    @GetMapping("/health/live")
    public Map<String, Object> healthLive() {
        return Map.of("status", "UP", "check", "live");
    }

    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, Object>> healthReady() {
        boolean ready = engine.ready();
        return ResponseEntity.status(ready ? 200 : 503)
                .body(Map.of("status", ready ? "UP" : "DOWN", "check", "ready"));
    }

    @GetMapping("/health")
    public Object health() {
        return engine.health();
    }

    @GetMapping("/metrics")
    public ResponseEntity<Object> metrics() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        Map<String, Long> snapshot = new LinkedHashMap<>(metrics.snapshot());
        snapshot.putAll(engine.resilienceMetrics());
        return ResponseEntity.ok(snapshot);
    }

    @GetMapping("/audit")
    public ResponseEntity<Object> audit(@RequestParam(required = false) String session,
            @RequestParam(defaultValue = "100") int limit) {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        if (session == null || session.isBlank()) return badRequest("session must not be blank");
        try {
            return ResponseEntity.ok(Map.of("data", engine.audit(SessionId.parse(session), limit)));
        } catch (IllegalArgumentException e) {
            return badRequest("invalid session id");
        }
    }

    @PostMapping("/sessions/{id}/rebuild-projection")
    public ResponseEntity<Object> rebuildProjection(@PathVariable String id) {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        try {
            return ResponseEntity.ok(engine.rebuildConversationProjection(SessionId.parse(id)));
        } catch (IllegalArgumentException e) {
            return badRequest("invalid session id");
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("_tag", "Conflict", "message", e.getMessage()));
        }
    }

    @GetMapping("/sessions/{id}/projection-status")
    public ResponseEntity<Object> projectionStatus(@PathVariable String id) {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        try {
            return ResponseEntity.ok(engine.verifyConversationProjection(SessionId.parse(id)));
        } catch (IllegalArgumentException e) {
            return badRequest("invalid session id");
        }
    }

    @GetMapping("/projections/drift")
    public ResponseEntity<Object> projectionDrift(@RequestParam(defaultValue = "100") int limit) {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        return ResponseEntity.ok(Map.of("data", engine.scanProjectionDrift(limit)));
    }

    @PostMapping("/projections/rebuild-drifted")
    public ResponseEntity<Object> rebuildDriftedProjections(@RequestParam(defaultValue = "100") int limit) {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        int rebuilt = 0;
        for (Engine.ProjectionDrift drift : engine.scanProjectionDrift(limit)) {
            if (!drift.verification().canRebuild()) continue;
            engine.rebuildConversationProjection(SessionId.parse(drift.sessionId()));
            rebuilt++;
        }
        return ResponseEntity.ok(Map.of("rebuilt", rebuilt));
    }

    @GetMapping("/addons")
    public ResponseEntity<Object> addons() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        return ResponseEntity.ok(engine.addonStatus());
    }

    @GetMapping("/config")
    public ResponseEntity<Object> config() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        return ResponseEntity.ok(engine.configEntries());
    }

    @PostMapping("/config/reload")
    public ResponseEntity<Object> reloadConfig() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        engine.reloadConfig();
        return ResponseEntity.ok(Map.of("status", "reloaded"));
    }

    @GetMapping("/location")
    public ResponseEntity<Object> location() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        return ResponseEntity.ok(engine.location());
    }

    @GetMapping("/llm/trace")
    public ResponseEntity<Object> llmTrace(@RequestParam(defaultValue = "-1") int offset,
            @RequestParam(defaultValue = "8000") int limit,
            @RequestParam(defaultValue = "-1") int tail) {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        try {
            Path configured = Path.of(llmLogPath).toAbsolutePath().normalize();
            List<Path> files = traceFiles(configured.getParent());
            if (files.isEmpty()) {
                for (String directory : new String[]{"/app/log", "/data/log", "."}) {
                    files = traceFiles(Path.of(directory));
                    if (!files.isEmpty()) break;
                }
            }
            files.sort(Comparator.comparingLong(AdminController::lastModified));
            int lim = limit <= 0 ? 8000 : limit;
            int wanted = tail > 0 ? Math.max(tail, lim) : Math.max(lim, 1);
            String full = readTail(files, wanted);
            int total = full.length();
            long totalBytes = 0;
            for (Path file : files) {
                try {
                    totalBytes += Files.size(file);
                } catch (RuntimeException | java.io.IOException e) {
                    LOG.fine("ignored: " + e.getMessage());
                }
            }
            int off = offset >= 0 ? Math.max(0, Math.min(offset, total)) : Math.max(0, total - lim);
            int end = Math.min(total, off + lim);
            String slice = full.substring(off, end);
            boolean hasMore = off > 0 || totalBytes > total;
            return ResponseEntity.ok(Map.of("data", slice, "offset", off, "limit", lim,
                    "hasMore", hasMore, "total", total));
        } catch (RuntimeException | java.io.IOException e) {
            return badRequest(e.getMessage() == null ? "cannot read llm trace" : e.getMessage());
        }
    }

    @GetMapping("/permission/request")
    public ResponseEntity<Object> openPermissions() {
        ResponseEntity<Object> denied = requireRole("admin");
        if (denied != null) return denied;
        List<Map<String, Object>> data = engine.allPendingPermissions().stream()
                .map(AdminController::toMap).toList();
        return ResponseEntity.ok(Map.of("location", engine.location(), "data", data));
    }

    private static Map<String, Object> toMap(
            de.augmentia.oc.engine.core.contract.permission.PermissionRequest request) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", request.id().value());
        map.put("sessionId", request.sessionId().value());
        map.put("action", request.action());
        map.put("resources", request.resources());
        map.put("save", request.save());
        map.put("message", request.message());
        return map;
    }

    private static long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (RuntimeException | java.io.IOException e) {
            return 0L;
        }
    }

    private static List<Path> traceFiles(Path directory) {
        List<Path> files = new ArrayList<>();
        if (directory == null || !Files.isDirectory(directory)) return files;
        try (var stream = Files.list(directory)) {
            for (Path path : stream.toList()) {
                if (!Files.isRegularFile(path)) continue;
                String name = path.getFileName().toString();
                if (!name.startsWith("llm.log")) continue;
                if (name.endsWith(".lck")) continue;
                files.add(path);
            }
        } catch (RuntimeException | java.io.IOException e) {
            LOG.fine("ignored: " + e.getMessage());
        }
        return files;
    }

    private static String readTail(List<Path> files, int maxChars) throws java.io.IOException {
        StringBuilder builder = new StringBuilder();
        for (int i = files.size() - 1; i >= 0 && builder.length() < maxChars; i--) {
            Path file = files.get(i);
            byte[] bytes;
            try {
                long size = Files.size(file);
                long keep = Math.min(size, maxChars - builder.length() + 1L);
                try (var in = Files.newInputStream(file)) {
                    in.skipNBytes(size - keep);
                    bytes = in.readNBytes((int) keep);
                }
            } catch (RuntimeException | java.io.IOException e) {
                LOG.fine("ignored: " + e.getMessage());
                continue;
            }
            builder.insert(0, new String(bytes, StandardCharsets.UTF_8) + "\n");
        }
        String all = builder.toString();
        if (all.length() > maxChars) all = all.substring(all.length() - maxChars);
        return all;
    }
}
