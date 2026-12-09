package de.augmentia.qoc.host.legacy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Strangler Fig S3: port of the Quarkus {@code CapabilityRateLimitFilter}
 * (JAX-RS request filter) as a servlet filter. Rate-limits the public
 * token-capability endpoints.
 */
@Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 5)
public final class CapabilityRateLimitServletFilter extends OncePerRequestFilter {

    private final int limitPerMinute;

    public CapabilityRateLimitServletFilter(int limitPerMinute) {
        this.limitPerMinute = limitPerMinute;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path != null && (path.contains("/api/approval/") || path.contains("/api/question/"))
                && !de.augmentia.oc.engine.http.CapabilityRateLimiter.allow(
                        request.getRemoteAddr(), this.limitPerMinute)) {
            response.setStatus(429);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"_tag\":\"TooManyRequests\",\"message\":\"too many capability requests\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
