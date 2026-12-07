package de.augmentia.oc.engine.http;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;

/** Baseline browser security headers for the embedded UI and API responses. */
@Provider
public class SecurityHeadersFilter implements ContainerResponseFilter {

    private static final String CSP = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self' 'unsafe-inline'",
            "img-src 'self' data:",
            "font-src 'self' data:",
            "connect-src 'self' http: https:",
            "frame-ancestors 'none'",
            "base-uri 'self'",
            "form-action 'self'");

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) {
        if (response.getHeaders().getFirst("X-Content-Type-Options") == null) {
            response.getHeaders().putSingle("X-Content-Type-Options", "nosniff");
        }
        if (response.getHeaders().getFirst("X-Frame-Options") == null) {
            response.getHeaders().putSingle("X-Frame-Options", "DENY");
        }
        if (response.getHeaders().getFirst("Referrer-Policy") == null) {
            response.getHeaders().putSingle("Referrer-Policy", "no-referrer");
        }
        if (response.getHeaders().getFirst("Content-Security-Policy") == null) {
            response.getHeaders().putSingle("Content-Security-Policy", CSP);
        }
    }
}
