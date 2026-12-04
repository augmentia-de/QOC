package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionInfo;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Core HITL summary and permission inbox. This resource is engine-only safe:
 * it does not import or call the workflow runner.
 *
 * <p>Questions stay in {@link QuestionResource}; this resource only exposes the
 * aggregate counters and the pending tool approvals across visible sessions so
 * the HITL UI can work without workflow runs.</p>
 */
@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class HitlResource {

    @Inject
    Engine engine;

    @Inject
    WebQuestionSource questionSource;

    @Inject
    SessionAccessGuard accessGuard;

    @GET
    @Path("/hitl/summary")
    public Response summary() {
        String user = accessGuard.currentUser();
        boolean admin = accessGuard.isAdmin();
        List<PermissionRow> permissions = permissionsFor(user, admin);
        int questions = visibleQuestions(user, admin);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("questions", questions);
        body.put("permissions", permissions.size());
        body.put("workflowTasks", 0);
        return Response.ok(body).build();
    }

    @GET
    @Path("/hitl/permissions")
    public Response permissions() {
        String user = accessGuard.currentUser();
        boolean admin = accessGuard.isAdmin();
        List<PermissionRow> rows = permissionsFor(user, admin);
        List<Map<String, Object>> data = new ArrayList<>();
        for (PermissionRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.id());
            item.put("sessionId", row.sessionId());
            item.put("action", row.action());
            item.put("resources", row.resources());
            item.put("save", row.save());
            item.put("message", row.message());
            data.add(item);
        }
        return Response.ok(Map.of("data", data)).build();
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

    private record PermissionRow(
            String id,
            String sessionId,
            String action,
            List<String> resources,
            List<String> save,
            String message) {
    }
}
