package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.runtime.tool.shell.ProcessRegistry;
import de.augmentia.oc.engine.runtime.tool.subagent.BackgroundTasks;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code SessionTaskResource}: shell processes and
 * background tasks of a session, with kill/cancel.
 */
@RestController
@RequestMapping("/api")
public class SessionTaskController {

    private final Engine engine;
    private final SessionAccessGuard accessGuard;

    public SessionTaskController(Engine engine, SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/session/{id}/processes")
    public ResponseEntity<Map<String, Object>> processes(@PathVariable String id) {
        ResponseEntity<Map<String, Object>> denied = requireAccess(id);
        if (denied != null) return denied;
        try {
            List<Map<String, Object>> data = engine.processes(SessionId.parse(id)).stream()
                    .map(SessionTaskController::process).toList();
            return ResponseEntity.ok(Map.of("data", data));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/processes/{processId}/kill")
    public ResponseEntity<Map<String, Object>> killProcess(@PathVariable String id,
            @PathVariable String processId) {
        ResponseEntity<Map<String, Object>> denied = requireAccess(id);
        if (denied != null) return denied;
        try {
            boolean killed = engine.killProcess(SessionId.parse(id), processId);
            return ResponseEntity.ok(Map.of("killed", killed));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @GetMapping("/session/{id}/tasks")
    public ResponseEntity<Map<String, Object>> tasks(@PathVariable String id) {
        ResponseEntity<Map<String, Object>> denied = requireAccess(id);
        if (denied != null) return denied;
        try {
            List<Map<String, Object>> data = engine.tasks(SessionId.parse(id)).stream()
                    .map(SessionTaskController::task).toList();
            return ResponseEntity.ok(Map.of("data", data));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @PostMapping("/session/{id}/tasks/{taskId}/cancel")
    public ResponseEntity<Map<String, Object>> cancelTask(@PathVariable String id,
            @PathVariable String taskId) {
        ResponseEntity<Map<String, Object>> denied = requireAccess(id);
        if (denied != null) return denied;
        try {
            boolean cancelled = engine.cancelTask(SessionId.parse(id), taskId);
            return ResponseEntity.ok(Map.of("cancelled", cancelled));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    private ResponseEntity<Map<String, Object>> requireAccess(String sessionId) {
        var denied = accessGuard.requireAccess(sessionId);
        if (denied == null) return null;
        return ResponseEntity.status(denied.getStatus())
                .body(Map.of("_tag", "Forbidden", "message", "not session owner"));
    }

    private static Map<String, Object> process(ProcessRegistry.Snapshot process) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", process.id());
        dto.put("state", process.state().name().toLowerCase());
        dto.put("command", process.command());
        dto.put("stdout", process.stdout());
        dto.put("stderr", process.stderr());
        process.exit().ifPresent(exit -> dto.put("exit", exit));
        dto.put("started", process.started().toString());
        if (process.finished() != null) dto.put("finished", process.finished().toString());
        return dto;
    }

    private static Map<String, Object> task(BackgroundTasks.Snapshot task) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", task.id());
        dto.put("state", task.state().name().toLowerCase());
        dto.put("agent", task.agent());
        dto.put("text", task.text());
        dto.put("error", task.error());
        task.childSession().ifPresent(child -> dto.put("childSession", child.value()));
        dto.put("tokens", task.usage().total());
        dto.put("created", task.created().toString());
        if (task.finished() != null) dto.put("finished", task.finished().toString());
        return dto;
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "InvalidRequestError",
                "message", message == null ? "invalid request" : message));
    }
}
