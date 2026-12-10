package de.augmentia.qoc.host.legacy;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.springframework.web.servlet.HandlerAdapter;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Strangler Fig S2: invokes a matched legacy JAX-RS resource method and writes
 * the {@link Response} as the servlet response.
 */
public final class JaxRsHandlerAdapter implements HandlerAdapter {

    /** Upper bound for one SSE connection on a servlet thread. */
    public static final java.time.Duration DEFAULT_STREAM_TIMEOUT = java.time.Duration.ofMinutes(5);

    private final ObjectMapper json = legacyMapper();

    /** Jackson 2 with the modules the legacy domain types rely on. */
    private static ObjectMapper legacyMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        mapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return mapper;
    }
    private final java.time.Duration streamTimeout;

    public JaxRsHandlerAdapter() {
        this(DEFAULT_STREAM_TIMEOUT);
    }

    public JaxRsHandlerAdapter(java.time.Duration streamTimeout) {
        if (streamTimeout == null || streamTimeout.isNegative() || streamTimeout.isZero()) {
            throw new IllegalArgumentException("streamTimeout must be positive");
        }
        this.streamTimeout = streamTimeout;
    }

    @Override
    public boolean supports(Object handler) {
        return handler instanceof LegacyHandler;
    }

    @Override
    public ModelAndView handle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        LegacyHandler legacy = (LegacyHandler) handler;
        Object[] arguments = resolveArguments(legacy, request);
        Object result;
        try {
            legacy.method().setAccessible(true);
            result = legacy.method().invoke(legacy.bean(), arguments);
        } catch (InvocationTargetException e) {
            writeFailure(e.getCause() == null ? e : e.getCause(), response);
            return null;
        }
        writeResult(result, legacy, response);
        return null;
    }

    // ------------------------------------------------------------------
    // Arguments
    // ------------------------------------------------------------------

    private Object[] resolveArguments(LegacyHandler legacy, HttpServletRequest request) throws IOException {
        Parameter[] parameters = legacy.method().getParameters();
        Object[] arguments = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            Parameter parameter = parameters[i];
            PathParam pathParam = parameter.getAnnotation(PathParam.class);
            QueryParam queryParam = parameter.getAnnotation(QueryParam.class);
            HeaderParam headerParam = parameter.getAnnotation(HeaderParam.class);
            DefaultValue defaultValue = parameter.getAnnotation(DefaultValue.class);
            if (pathParam != null) {
                arguments[i] = convert(legacy.pathVariables().get(pathParam.value()), parameter.getType());
            } else if (queryParam != null) {
                String raw = request.getParameter(queryParam.value());
                if (raw == null && defaultValue != null) raw = defaultValue.value();
                arguments[i] = convert(raw, parameter.getType());
            } else if (headerParam != null) {
                String raw = request.getHeader(headerParam.value());
                if (raw == null && defaultValue != null) raw = defaultValue.value();
                arguments[i] = convert(raw, parameter.getType());
            } else if (parameter.getType() == HttpServletRequest.class) {
                arguments[i] = request;
            } else if (parameter.getType() == HttpServletResponse.class) {
                arguments[i] = null; // resolved by the caller's response
            } else {
                arguments[i] = readBody(request, parameter);
            }
        }
        return arguments;
    }

    private Object readBody(HttpServletRequest request, Parameter parameter) throws IOException {
        InputStream input = request.getInputStream();
        if (input == null) return null;
        byte[] bytes = input.readAllBytes();
        if (bytes.length == 0) return null;
        Class<?> type = parameter.getType();
        if (type == String.class) return new String(bytes, StandardCharsets.UTF_8);
        if (type == byte[].class) return bytes;
        if (type == Map.class || type == List.class || type == Object.class || !type.isPrimitive()) {
            return this.json.readValue(bytes, this.json.getTypeFactory()
                    .constructType(parameter.getParameterizedType()));
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static Object convert(String raw, Class<?> type) {
        if (raw == null) {
            if (type == Integer.class) return null;
            if (type == Long.class) return null;
            if (type == Boolean.class) return null;
            if (type.isPrimitive()) return primitiveDefault(type);
            return null;
        }
        if (type == String.class || type == Object.class) return raw;
        if (type == int.class || type == Integer.class) return Integer.valueOf(raw.trim());
        if (type == long.class || type == Long.class) return Long.valueOf(raw.trim());
        if (type == boolean.class || type == Boolean.class) return Boolean.valueOf(raw.trim());
        if (type == double.class || type == Double.class) return Double.valueOf(raw.trim());
        return raw;
    }

    private static Object primitiveDefault(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0d;
        return null;
    }

    // ------------------------------------------------------------------
    // Result
    // ------------------------------------------------------------------

    private void writeResult(Object result, LegacyHandler legacy, HttpServletResponse response)
            throws IOException {
        if (result == null) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        if (result instanceof java.util.concurrent.Flow.Publisher<?> flowPublisher) {
            streamServerSentEvents(flowPublisher, response);
            return;
        }
        if (result instanceof org.reactivestreams.Publisher<?> reactivePublisher) {
            streamServerSentEvents(org.reactivestreams.FlowAdapters.toFlowPublisher(reactivePublisher), response);
            return;
        }
        if (result instanceof Response jaxRs) {
            response.setStatus(jaxRs.getStatus());
            jaxRs.getHeaders().forEach((name, values) -> {
                for (Object value : values) {
                    response.addHeader(name, String.valueOf(value));
                }
            });
            Object entity = jaxRs.getEntity();
            if (entity != null) {
                writeEntity(entity, jaxRs.getMediaType(), response);
            }
            return;
        }
        response.setStatus(HttpServletResponse.SC_OK);
        writeEntity(result, mediaType(legacy.produces()), response);
    }

    /**
     * Bridges a reactive stream (SmallRye {@code Multi}, Reactor, ...) to a
     * server-sent-events response. Each item is one JSON/text event and is
     * written as {@code data:} lines. The servlet thread blocks until the
     * stream completes, fails or the timeout expires.
     */
    private void streamServerSentEvents(java.util.concurrent.Flow.Publisher<?> publisher,
            HttpServletResponse response) throws IOException {
        java.io.PrintWriter writer = response.getWriter();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean committed = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Flow.Subscription> subscription =
                new java.util.concurrent.atomic.AtomicReference<>();
        publisher.subscribe(new java.util.concurrent.Flow.Subscriber<Object>() {
            @Override
            public void onSubscribe(java.util.concurrent.Flow.Subscription value) {
                subscription.set(value);
                value.request(1);
            }

            @Override
            public void onNext(Object item) {
                try {
                    if (committed.compareAndSet(false, true)) {
                        response.setStatus(HttpServletResponse.SC_OK);
                        response.setContentType("text/event-stream");
                        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    }
                    writeSseData(writer, String.valueOf(item));
                    writer.flush();
                    subscription.get().request(1);
                } catch (RuntimeException e) {
                    subscription.get().cancel();
                    done.countDown();
                }
            }

            @Override
            public void onError(Throwable error) {
                failure.set(error);
                done.countDown();
            }

            @Override
            public void onComplete() {
                done.countDown();
            }
        });
        try {
            done.await(this.streamTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        java.util.concurrent.Flow.Subscription active = subscription.get();
        if (active != null && done.getCount() > 0) {
            active.cancel();
        }
        Throwable error = failure.get();
        if (error != null && !committed.get()) {
            writeFailure(error, response);
        }
    }

    private static void writeSseData(java.io.PrintWriter writer, String item) {
        for (String line : item.split("\n", -1)) {
            writer.write("data: " + line + "\n");
        }
        writer.write("\n");
    }

    private void writeEntity(Object entity, MediaType mediaType, HttpServletResponse response)
            throws IOException {
        if (entity instanceof String text) {
            if (mediaType != null) response.setContentType(mediaType.toString());
            else response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write(text);
            return;
        }
        if (entity instanceof byte[] bytes) {
            if (mediaType != null) response.setContentType(mediaType.toString());
            response.getOutputStream().write(bytes);
            return;
        }
        if (entity instanceof InputStream input) {
            if (mediaType != null) response.setContentType(mediaType.toString());
            input.transferTo(response.getOutputStream());
            return;
        }
        if (entity instanceof java.io.File file) {
            if (mediaType != null) response.setContentType(mediaType.toString());
            Files.copy(file.toPath(), response.getOutputStream());
            return;
        }
        if (entity instanceof Path path) {
            if (mediaType != null) response.setContentType(mediaType.toString());
            Files.copy(path, response.getOutputStream());
            return;
        }
        response.setContentType(mediaType == null ? MediaType.APPLICATION_JSON : mediaType.toString());
        this.json.writeValue(response.getOutputStream(), entity);
    }

    private void writeFailure(Throwable error, HttpServletResponse response) throws IOException {
        if (error instanceof WebApplicationException web) {
            Response jaxRs = web.getResponse();
            response.setStatus(jaxRs.getStatus());
            Object entity = jaxRs.getEntity();
            if (entity != null) writeEntity(entity, jaxRs.getMediaType(), response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        response.setContentType("application/json");
        this.json.writeValue(response.getOutputStream(), java.util.Map.of(
                "_tag", "InternalServerError",
                "message", error == null ? "error" : String.valueOf(error.getMessage())));
    }

    private static MediaType mediaType(String produces) {
        if (produces == null || produces.isBlank()) return null;
        String first = produces.split(",")[0].trim();
        int semicolon = first.indexOf(';');
        String type = semicolon < 0 ? first : first.substring(0, semicolon);
        String charset = semicolon < 0 ? null : first.substring(semicolon + 1).trim();
        MediaType parsed = MediaType.valueOf(type);
        return charset == null ? parsed : parsed.withCharset(charset.replace("charset=", "").trim());
    }
}
