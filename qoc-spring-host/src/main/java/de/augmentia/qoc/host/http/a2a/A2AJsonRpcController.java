package de.augmentia.qoc.host.http.a2a;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.a2aproject.sdk.jsonrpc.common.json.IdJsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.json.InvalidParamsJsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.MethodNotFoundJsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2AErrorResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2ARequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2AResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CancelTaskRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CancelTaskResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CreateTaskPushNotificationConfigRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CreateTaskPushNotificationConfigResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.DeleteTaskPushNotificationConfigRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.DeleteTaskPushNotificationConfigResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetExtendedAgentCardRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetExtendedAgentCardResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskPushNotificationConfigRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskPushNotificationConfigResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTaskPushNotificationConfigsRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTaskPushNotificationConfigsResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.NonStreamingJSONRPCRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SubscribeToTaskRequest;
import org.a2aproject.sdk.grpc.utils.JSONRPCUtils;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.AuthenticatedUser;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.server.auth.User;
import org.a2aproject.sdk.server.util.sse.SseFormatter;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.InternalError;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.a2aproject.sdk.spec.InvalidRequestError;
import org.a2aproject.sdk.spec.JSONParseError;
import org.a2aproject.sdk.spec.MethodNotFoundError;
import org.a2aproject.sdk.spec.UnsupportedOperationError;
import org.a2aproject.sdk.transport.jsonrpc.context.JSONRPCContextKeys;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Spring MVC counterpart of the A2A SDK's Quarkus {@code A2AServerRoutes}:
 * serves the agent card and the JSON-RPC endpoint ({@code POST /}) with JSON
 * and server-sent-events responses.
 *
 * <p>Only the HTTP transport is ported; the protocol work stays in the SDK
 * {@link JSONRPCHandler}.</p>
 */
@RestController
@ConditionalOnProperty(name = "engine.a2a.server.enabled", havingValue = "true")
public class A2AJsonRpcController {

    private static final String AGENT_CARD_PATH = "/.well-known/agent-card.json";

    private final JSONRPCHandler handler;
    private final AgentCard agentCard;
    private final ObjectMapper json;
    private final de.augmentia.oc.engine.http.security.PrincipalContext principalContext;

    public A2AJsonRpcController(JSONRPCHandler handler, AgentCard agentCard, ObjectMapper json,
            de.augmentia.oc.engine.http.security.PrincipalContext principalContext) {
        this.handler = handler;
        this.agentCard = agentCard;
        this.json = json;
        this.principalContext = principalContext;
    }

    @GetMapping(AGENT_CARD_PATH)
    public void agentCard(HttpServletResponse response) throws IOException {
        response.setStatus(200);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        this.json.writeValue(response.getOutputStream(), this.agentCard);
    }

    @PostMapping(path = "/", consumes = MediaType.APPLICATION_JSON_VALUE)
    public void handle(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String body = new String(request.getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        ServerCallContext context = callContext(request);
        A2AResponse<?> nonStreaming = null;
        Flow.Publisher<? extends A2AResponse<?>> streaming = null;
        A2AErrorResponse error = null;
        try {
            A2ARequest<?> a2aRequest = JSONRPCUtils.parseRequestBody(body, null);
            context.getState().put(JSONRPCContextKeys.METHOD_NAME_KEY, a2aRequest.getMethod());
            if (a2aRequest instanceof NonStreamingJSONRPCRequest<?> nonStreamingRequest) {
                nonStreaming = processNonStreaming(nonStreamingRequest, context);
            } else {
                streaming = processStreaming(a2aRequest, context);
            }
        } catch (A2AError e) {
            error = new A2AErrorResponse(e);
        } catch (InvalidParamsJsonMappingException e) {
            error = new A2AErrorResponse(e.getId(), new InvalidParamsError(null, e.getMessage(), null));
        } catch (MethodNotFoundJsonMappingException e) {
            error = new A2AErrorResponse(e.getId(), new MethodNotFoundError(null, e.getMessage(), null));
        } catch (IdJsonMappingException e) {
            error = new A2AErrorResponse(e.getId(), new InvalidRequestError(null, e.getMessage(), null));
        } catch (JsonMappingException e) {
            error = new A2AErrorResponse(new InvalidRequestError(null, e.getMessage(), null));
        } catch (JsonProcessingException e) {
            error = new A2AErrorResponse(new JSONParseError(e.getMessage()));
        } catch (RuntimeException e) {
            error = isJsonError(e)
                    ? new A2AErrorResponse(new JSONParseError(e.getMessage()))
                    : new A2AErrorResponse(new InternalError("Internal error"));
        }
        if (error != null) {
            writeJson(response, serialize(error));
        } else if (streaming != null) {
            writeStream(streaming, response);
        } else {
            writeJson(response, serialize(nonStreaming));
        }
    }

    /** Malformed JSON surfaces as a provider-specific runtime exception. */
    private static boolean isJsonError(RuntimeException error) {
        for (Class<?> type = error.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            String name = type.getSimpleName();
            if (name.contains("JsonSyntax") || name.contains("JsonParse") || name.contains("JsonProcessing")) {
                return true;
            }
        }
        return false;
    }

    private A2AResponse<?> processNonStreaming(NonStreamingJSONRPCRequest<?> request,
            ServerCallContext context) throws A2AError {
        if (request instanceof GetTaskRequest req) return this.handler.onGetTask(req, context);
        if (request instanceof CancelTaskRequest req) return this.handler.onCancelTask(req, context);
        if (request instanceof ListTasksRequest req) return this.handler.onListTasks(req, context);
        if (request instanceof CreateTaskPushNotificationConfigRequest req) {
            return this.handler.setPushNotificationConfig(req, context);
        }
        if (request instanceof GetTaskPushNotificationConfigRequest req) {
            return this.handler.getPushNotificationConfig(req, context);
        }
        if (request instanceof SendMessageRequest req) return this.handler.onMessageSend(req, context);
        if (request instanceof ListTaskPushNotificationConfigsRequest req) {
            return this.handler.listPushNotificationConfigs(req, context);
        }
        if (request instanceof DeleteTaskPushNotificationConfigRequest req) {
            return this.handler.deletePushNotificationConfig(req, context);
        }
        if (request instanceof GetExtendedAgentCardRequest req) {
            return this.handler.onGetExtendedCardRequest(req, context);
        }
        return new A2AErrorResponse(request.getId(), new UnsupportedOperationError());
    }

    private Flow.Publisher<? extends A2AResponse<?>> processStreaming(A2ARequest<?> request,
            ServerCallContext context) {
        try {
            Flow.Publisher<? extends A2AResponse<?>> publisher;
            if (request instanceof SendStreamingMessageRequest req) {
                this.handler.authorizeTaskAccess(req.getParams().message().taskId(), context,
                        org.a2aproject.sdk.server.auth.TaskOperation.MESSAGE_SEND_STREAM);
                publisher = this.handler.onMessageSendStream(req, context);
            } else if (request instanceof SubscribeToTaskRequest req) {
                this.handler.authorizeTaskAccess(req.getParams().id(), context,
                        org.a2aproject.sdk.server.auth.TaskOperation.SUBSCRIBE_TO_TASK);
                publisher = this.handler.onSubscribeToTask(req, context);
            } else {
                return publisherOf(new A2AErrorResponse(request.getId(), new UnsupportedOperationError()));
            }
            return publisher;
        } catch (A2AError e) {
            return publisherOf(new A2AErrorResponse(request.getId(), e));
        }
    }

    private static Flow.Publisher<A2AResponse<?>> publisherOf(A2AResponse<?> response) {
        return subscriber -> {
            subscriber.onSubscribe(new Flow.Subscription() {
                @Override
                public void request(long n) {
                    subscriber.onNext(response);
                    subscriber.onComplete();
                }

                @Override
                public void cancel() {
                }
            });
        };
    }

    // ------------------------------------------------------------------
    // Call context
    // ------------------------------------------------------------------

    private ServerCallContext callContext(HttpServletRequest request) {
        User user = user();
        Map<String, Object> state = new LinkedHashMap<>();
        Map<String, java.util.List<String>> headers = new LinkedHashMap<>();
        java.util.Collections.list(request.getHeaderNames())
                .forEach(name -> headers.put(name, java.util.Collections.list(request.getHeaders(name))));
        state.put(JSONRPCContextKeys.HEADERS_KEY, headers);
        String version = request.getHeader("X-A2A-Version");
        return new ServerCallContext(user, state, Set.of(),
                version == null || version.isBlank() ? "1.0" : version);
    }

    private User user() {
        var principal = this.principalContext == null ? null : this.principalContext.get();
        if (principal == null || "anonymous".equals(principal.id())) {
            return UnauthenticatedUser.INSTANCE;
        }
        return new AuthenticatedUser(principal.id());
    }

    // ------------------------------------------------------------------
    // Responses
    // ------------------------------------------------------------------

    private static String serialize(A2AResponse<?> response) {
        if (response instanceof A2AErrorResponse error) {
            return JSONRPCUtils.toJsonRPCErrorResponse(error.getId(), error.getError());
        }
        if (response.getError() != null) {
            return JSONRPCUtils.toJsonRPCErrorResponse(response.getId(), response.getError());
        }
        return JSONRPCUtils.toJsonRPCResultResponse(response.getId(), convertToProto(response));
    }

    private static com.google.protobuf.MessageOrBuilder convertToProto(A2AResponse<?> response) {
        if (response instanceof GetTaskResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.task(r.getResult());
        } else if (response instanceof CancelTaskResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.task(r.getResult());
        } else if (response instanceof SendMessageResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.taskOrMessage(r.getResult());
        } else if (response instanceof ListTasksResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.listTasksResult(r.getResult());
        } else if (response instanceof CreateTaskPushNotificationConfigResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.createTaskPushNotificationConfigResponse(r.getResult());
        } else if (response instanceof GetTaskPushNotificationConfigResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.getTaskPushNotificationConfigResponse(r.getResult());
        } else if (response instanceof ListTaskPushNotificationConfigsResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.listTaskPushNotificationConfigsResponse(r.getResult());
        } else if (response instanceof DeleteTaskPushNotificationConfigResponse) {
            return com.google.protobuf.Empty.getDefaultInstance();
        } else if (response instanceof GetExtendedAgentCardResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.getExtendedCardResponse(r.getResult());
        } else if (response instanceof SendStreamingMessageResponse r) {
            return org.a2aproject.sdk.grpc.utils.ProtoUtils.ToProto.taskOrMessageStream(r.getResult());
        }
        throw new IllegalArgumentException("Unknown response type: " + response.getClass().getName());
    }

    private static void writeJson(HttpServletResponse response, String body) throws IOException {
        response.setStatus(200);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(body);
    }

    /** Writes the publisher as SSE on the servlet thread, cancelling when the client goes away. */
    private static void writeStream(Flow.Publisher<? extends A2AResponse<?>> publisher,
            HttpServletResponse response) throws IOException {
        response.setStatus(200);
        response.setContentType("text/event-stream");
        response.setCharacterEncoding(java.nio.charset.StandardCharsets.UTF_8.name());
        PrintWriter writer = response.getWriter();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();
        AtomicLong eventId = new AtomicLong();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        publisher.subscribe(new Flow.Subscriber<A2AResponse<?>>() {
            @Override
            public void onSubscribe(Flow.Subscription value) {
                subscription.set(value);
                value.request(1);
            }

            @Override
            public void onNext(A2AResponse<?> item) {
                try {
                    writer.write(SseFormatter.formatResponseAsSSE(item, eventId.getAndIncrement()));
                    writer.flush();
                    subscription.get().request(1);
                } catch (RuntimeException e) {
                    subscription.get().cancel();
                    done.countDown();
                }
            }

            @Override
            public void onError(Throwable throwable) {
                failure.set(throwable);
                done.countDown();
            }

            @Override
            public void onComplete() {
                done.countDown();
            }
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Flow.Subscription active = subscription.get();
            if (active != null) active.cancel();
        }
        if (failure.get() != null) {
            throw new IllegalStateException("A2A stream failed", failure.get());
        }
    }
}
