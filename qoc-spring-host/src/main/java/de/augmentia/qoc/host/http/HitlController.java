package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.oc.engine.http.WebQuestionSource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Native port of the Quarkus {@code HitlResource}: aggregate HITL counters and
 * the pending tool approvals across the visible sessions.
 */
@RestController
@RequestMapping("/api")
public class HitlController {

    private final Engine engine;
    private final WebQuestionSource questionSource;
    private final SessionAccessGuard accessGuard;

    public HitlController(Engine engine, WebQuestionSource questionSource, SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.questionSource = questionSource;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/hitl/summary")
    public Map<String, Object> summary() {
        String user = accessGuard.currentUser();
        boolean admin = accessGuard.isAdmin();
        List<PermissionRow> permissions = permissionsFor(user, admin);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("questions", visibleQuestions(user, admin));
        body.put("permissions", permissions.size());
        body.put("workflowTasks", 0);
        return body;
    }

    @GetMapping("/hitl/permissions")
    public Map<String, Object> permissions() {
        String user = accessGuard.currentUser();
        boolean admin = accessGuard.isAdmin();
        List<Map<String, Object>> data = new ArrayList<>();
        for (PermissionRow row : permissionsFor(user, admin)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.id());
            item.put("sessionId", row.sessionId());
            item.put("action", row.action());
            item.put("resources", row.resources());
            item.put("save", row.save());
            item.put("message", row.message());
            data.add(item);
        }
        return Map.of("data", data);
    }

    private List<PermissionRow> permissionsFor(String user, boolean admin) {
        List<PermissionRow> rows = new ArrayList<>();
        if (engine == null) return rows;
        for (SessionInfo session : engine.listSessions(user, admin)) {
            for (var request : engine.pendingPermissions(session.id())) {
                rows.add(new PermissionRow(
                        request.id().value(),
                        request.sessionId().value(),
                        request.action(),
                        request.resources(),
                        request.save(),
                        request.message()));
            }
        }
        return rows;
    }

    private int visibleQuestions(String user, boolean admin) {
        if (questionSource == null) return 0;
        int count = 0;
        for (WebQuestionSource.Pending pending : questionSource.listPending()) {
            if (pending.session() != null
                    && !admin
                    && !engine.isOwner(engine.session(pending.session()).orElse(null), user)) {
                continue;
            }
            count++;
        }
        return count;
    }

    private record PermissionRow(String id, String sessionId, String action,
                                 List<String> resources, List<String> save, String message) {
    }
}
