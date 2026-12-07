package de.augmentia.oc.engine.http;

import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Map;

/** Rate-limits public token-capability endpoints (approval/question links). */
@Provider
@jakarta.annotation.Priority(Priorities.AUTHORIZATION)
public class CapabilityRateLimitFilter implements ContainerRequestFilter {

    @Inject
    CurrentVertxRequest currentVertxRequest;

    @ConfigProperty(name = "engine.http.capability-rate-limit-per-minute", defaultValue = "120")
    int limitPerMinute;

    @Override
    public void filter(ContainerRequestContext request) {
        String path = request.getUriInfo() == null ? "" : request.getUriInfo().getPath();
        if (path == null || (!path.contains("/api/approval/") && !path.contains("/api/question/"))) {
            return;
        }
        String remote = remoteAddress();
        if (!CapabilityRateLimiter.allow(remote, limitPerMinute)) {
            request.abortWith(Response.status(429)
                    .entity(Map.of("_tag", "TooManyRequests",
                            "message", "too many capability requests"))
                    .build());
        }
    }

    private String remoteAddress() {
        try {
            var context = currentVertxRequest == null ? null : currentVertxRequest.getCurrent();
            var address = context == null || context.request() == null
                    ? null : context.request().remoteAddress();
            return address == null ? null : address.hostAddress();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
