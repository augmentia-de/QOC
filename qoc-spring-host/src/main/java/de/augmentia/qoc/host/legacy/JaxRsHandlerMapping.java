package de.augmentia.qoc.host.legacy;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.OPTIONS;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.servlet.handler.AbstractHandlerMapping;

import jakarta.servlet.http.HttpServletRequest;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strangler Fig S2: a Spring MVC {@link org.springframework.web.servlet.HandlerMapping}
 * that serves the legacy JAX-RS resources.
 *
 * <p>Native {@code @RestController} routes are matched first (order 0); this
 * mapping runs after them (order 1), so a natively ported group automatically
 * shadows its legacy route. Spring's static resource handling comes last.</p>
 */
public final class JaxRsHandlerMapping extends AbstractHandlerMapping {

    private static final Pattern TEMPLATE = Pattern.compile("\\{([^}:]+)(?::([^}]+))?}");
    private static final Map<Class<? extends java.lang.annotation.Annotation>, String> HTTP_METHODS = Map.of(
            GET.class, "GET", POST.class, "POST", PUT.class, "PUT", DELETE.class, "DELETE",
            PATCH.class, "PATCH", OPTIONS.class, "OPTIONS", HEAD.class, "HEAD");

    private final List<Route> routes;

    public JaxRsHandlerMapping(ApplicationContext context) {
        List<Route> collected = new ArrayList<>(collect(context));
        // JAX-RS matches by specificity, not registration order: literal
        // segments beat templates, so the SPA catch-all is the last resort.
        collected.sort(java.util.Comparator.comparingInt(Route::specificity).reversed());
        this.routes = List.copyOf(collected);
        setOrder(1);
    }

    @Override
    protected Object getHandlerInternal(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (request.getContextPath() != null && !request.getContextPath().isEmpty()) {
            path = path.substring(request.getContextPath().length());
        }
        for (Route route : this.routes) {
            if (!route.httpMethod().equals(request.getMethod())) continue;
            Map<String, String> variables = route.match(path);
            if (variables != null) {
                return new LegacyHandler(route.bean(), route.method(), variables, route.produces());
            }
        }
        return null;
    }

    /** Number of registered legacy routes. */
    public int routeCount() {
        return this.routes.size();
    }

    private static List<Route> collect(ApplicationContext context) {
        List<Route> routes = new ArrayList<>();
        for (Map.Entry<String, Object> entry : context.getBeansWithAnnotation(Path.class).entrySet()) {
            Object bean = entry.getValue();
            Class<?> beanClass = org.springframework.aop.support.AopUtils.getTargetClass(bean);
            Path classPath = AnnotatedElementUtils.findMergedAnnotation(beanClass, Path.class);
            if (classPath == null) continue;
            String base = classPath.value();
            for (Method method : ReflectionUtils.getAllDeclaredMethods(beanClass)) {
                if (Modifier.isStatic(method.getModifiers())) continue;
                String httpMethod = httpMethod(method);
                if (httpMethod == null) continue;
                Path methodPath = AnnotatedElementUtils.findMergedAnnotation(method, Path.class);
                String full = normalize(base + "/" + (methodPath == null ? "" : methodPath.value()));
                Produces produces = AnnotatedElementUtils.findMergedAnnotation(method, Produces.class);
                if (produces == null) {
                    produces = AnnotatedElementUtils.findMergedAnnotation(beanClass, Produces.class);
                }
                routes.add(new Route(bean, method, httpMethod, full, pattern(full),
                        variables(full), produces == null ? null : String.join(",", produces.value())));
            }
        }
        return List.copyOf(routes);
    }

    private static String httpMethod(Method method) {
        for (Map.Entry<Class<? extends java.lang.annotation.Annotation>, String> entry : HTTP_METHODS.entrySet()) {
            if (AnnotatedElementUtils.hasAnnotation(method, entry.getKey())) return entry.getValue();
        }
        return null;
    }

    static String normalize(String path) {
        String result = path == null ? "" : path.trim();
        result = result.replaceAll("/{2,}", "/");
        if (!result.startsWith("/")) result = "/" + result;
        while (result.length() > 1 && result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    static Pattern pattern(String path) {
        StringBuilder regex = new StringBuilder("^");
        Matcher matcher = TEMPLATE.matcher(path);
        int last = 0;
        while (matcher.find()) {
            regex.append(Pattern.quote(path.substring(last, matcher.start())));
            String expression = matcher.group(2);
            regex.append('(').append(expression == null ? "[^/]+" : expression).append(')');
            last = matcher.end();
        }
        regex.append(Pattern.quote(path.substring(last))).append("/?$");
        return Pattern.compile(regex.toString());
    }

    static List<String> variables(String path) {
        List<String> names = new ArrayList<>();
        Matcher matcher = TEMPLATE.matcher(path);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return List.copyOf(names);
    }

    private record Route(Object bean, Method method, String httpMethod, String path,
                         Pattern pattern, List<String> variables, String produces) {

        /** Literal segments count 10, template segments 1. */
        int specificity() {
            int score = 0;
            for (String segment : path.split("/")) {
                if (segment.isBlank()) continue;
                score += segment.startsWith("{") ? 1 : 10;
            }
            return score;
        }

        Map<String, String> match(String path) {
            Matcher matcher = pattern.matcher(path);
            if (!matcher.matches()) return null;
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < variables.size(); i++) {
                values.put(variables.get(i), matcher.group(i + 1));
            }
            return values;
        }
    }
}
