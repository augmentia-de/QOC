package de.augmentia.oc.engine.http;

import de.augmentia.qoc.team.api.TeamError;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.LinkedHashMap;
import java.util.Map;

/** Maps {@link TeamError} to HTTP status codes and a stable body. */
public final class TeamErrors {

    private TeamErrors() {
    }

    public static Response http(TeamError error) {
        int status;
        String tag;
        if (error instanceof TeamError.NotFound) {
            status = 404;
            tag = "NotFound";
        } else if (error instanceof TeamError.Forbidden) {
            status = 403;
            tag = "Forbidden";
        } else if (error instanceof TeamError.Conflict) {
            status = 409;
            tag = "Conflict";
        } else if (error instanceof TeamError.Invalid) {
            status = 400;
            tag = "Invalid";
        } else if (error instanceof TeamError.PolicyDenied) {
            status = 422;
            tag = "PolicyDenied";
        } else if (error instanceof TeamError.Disabled) {
            status = 409;
            tag = "TeamDisabled";
        } else {
            status = 500;
            tag = "TeamError";
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("_tag", tag);
        body.put("message", error.getMessage() == null ? "" : error.getMessage());
        body.put("code", code(error));
        return Response.status(status).type(MediaType.APPLICATION_JSON).entity(body).build();
    }

    public static String code(TeamError error) {
        if (error instanceof TeamError.Disabled) return "team_disabled";
        if (error instanceof TeamError.PolicyDenied) return "team_policy_denied";
        if (error instanceof TeamError.NotFound) return "team_not_found";
        if (error instanceof TeamError.Forbidden) return "team_forbidden";
        if (error instanceof TeamError.Conflict) return "team_conflict";
        if (error instanceof TeamError.Invalid) return "team_invalid";
        return "team_error";
    }
}
