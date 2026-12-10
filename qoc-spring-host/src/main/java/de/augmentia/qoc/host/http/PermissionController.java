package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.permission.Reply;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.Engine;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code PermissionResource}: pending tool
 * permissions of a session and their replies.
 */
@RestController
@RequestMapping("/api")
public class PermissionController {

    private final Engine engine;
    private final SessionAccess access;

    public PermissionController(Engine engine, SessionAccess access) {
        this.engine = engine;
        this.access = access;
    }

    @GetMapping("/session/{id}/permission")
    public ResponseEntity<Map<String, Object>> sessionPermissions(@PathVariable String id,
            @RequestParam(defaultValue = "false") boolean includeChildren) {
        ResponseEntity<Map<String, Object>> denied = access.requireAccess(id);
        if (denied != null) return denied;
        try {
            SessionId session = SessionId.parse(id);
            List<PermissionRequest> pending = includeChildren
                    ? engine.pendingPermissionsForChildren(session)
                    : engine.pendingPermissions(session);
            List<Map<String, Object>> data = pending.stream().map(PermissionController::toMap).toList();
            return ResponseEntity.ok(Map.of("data", data));
        } catch (IllegalArgumentException e) {
            return badRequest("invalid session id");
        }
    }

    @PostMapping("/session/{id}/permission/{requestId}/reply")
    public ResponseEntity<Map<String, Object>> replyPermission(@PathVariable String id,
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> body) {
        ResponseEntity<Map<String, Object>> denied = access.requireAccess(id);
        if (denied != null) return denied;
        try {
            SessionId session = SessionId.parse(id);
            PermissionRequestId permissionId = PermissionRequestId.parse(requestId);
            String replyValue = body == null ? null : (String) body.get("reply");
            Reply reply = replyValue == null ? Reply.ONCE : Reply.valueOf(replyValue.toUpperCase());
            String feedback = body == null ? null : (String) body.get("feedback");
            Option<String> feedbackOption = feedback == null || feedback.isBlank()
                    ? Option.none() : Option.some(feedback);
            boolean knownAsync = engine.pendingPermissions(session).stream()
                    .anyMatch(request -> request.id().value().equals(permissionId.value()));
            var outcome = engine.replyPermission(session, permissionId, reply, feedbackOption);
            engine.resolvePermission(session, permissionId, reply, feedbackOption);
            if (outcome.isEmpty() && !knownAsync) {
                return ResponseEntity.status(404).body(Map.of(
                        "_tag", "PermissionNotFoundError",
                        "requestID", requestId,
                        "message", "no open permission request"));
            }
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return badRequest("invalid id");
        }
    }

    private static Map<String, Object> toMap(PermissionRequest request) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", request.id().value());
        map.put("sessionId", request.sessionId().value());
        map.put("action", request.action());
        map.put("resources", request.resources());
        map.put("save", request.save());
        map.put("message", request.message());
        return map;
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest",
                "message", message == null ? "bad request" : message));
    }
}
