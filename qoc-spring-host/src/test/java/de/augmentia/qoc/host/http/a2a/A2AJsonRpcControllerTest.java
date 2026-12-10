package de.augmentia.qoc.host.http.a2a;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.core.UriInfo;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.TaskPushNotificationConfig;
import org.a2aproject.sdk.spec.TaskQueryParams;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.CancelTaskParams;
import org.a2aproject.sdk.spec.DeleteTaskPushNotificationConfigParams;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.GetTaskPushNotificationConfigParams;
import org.a2aproject.sdk.spec.ListTaskPushNotificationConfigsParams;
import org.a2aproject.sdk.spec.ListTaskPushNotificationConfigsResult;
import org.a2aproject.sdk.spec.ListTasksParams;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResult;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.StreamingEventKind;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskIdParams;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatus;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.concurrent.Flow;

import static org.assertj.core.api.Assertions.assertThat;

class A2AJsonRpcControllerTest {

    private final A2AJsonRpcController controller = new A2AJsonRpcController(
            new JSONRPCHandler(agentCard(), requestHandler(), Runnable::run),
            agentCard(), new ObjectMapper(),
            new de.augmentia.oc.engine.http.security.PrincipalContext());

    @Test
    void getTaskIsServedAsJsonRpc() throws Exception {
        MockHttpServletRequest request = post(
                "{\"jsonrpc\":\"2.0\",\"id\":\"1\",\"method\":\"GetTask\",\"params\":{\"id\":\"task-1\"}}");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.handle(new String(request.getContentAsByteArray()), request, response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).contains("application/json");
        assertThat(response.getContentAsString())
                .contains("\"jsonrpc\":\"2.0\"")
                .contains("\"id\":1")
                .contains("\"result\"")
                .contains("task-1");
    }

    @Test
    void malformedJsonYieldsAParseError() throws Exception {
        MockHttpServletRequest request = post("{not json");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.handle(new String(request.getContentAsByteArray()), request, response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"code\":-32700");
    }

    @Test
    void agentCardIsServedAsJson() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/.well-known/agent-card.json");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.agentCard(response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"name\":\"test-agent\"");
    }

    private static MockHttpServletRequest post(String body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
        request.setContentType("application/json");
        request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return request;
    }

    private static AgentCard agentCard() {
        return AgentCard.builder()
                .name("test-agent")
                .description("test")
                .version("1.0.0")
                .url("http://localhost:8080/")
                .supportedInterfaces(List.of(new org.a2aproject.sdk.spec.AgentInterface(
                        org.a2aproject.sdk.spec.TransportProtocol.JSONRPC.asString(),
                        "http://localhost:8080/", null, "1.0")))
                .capabilities(AgentCapabilities.builder().build())
                .defaultInputModes(List.of("text"))
                .defaultOutputModes(List.of("text"))
                .skills(List.of())
                .build();
    }

    /** Minimal handler returning a fixed task. */
    private static RequestHandler requestHandler() {
        Task task = Task.builder()
                .id("task-1")
                .contextId("context-1")
                .status(new TaskStatus(TaskState.TASK_STATE_COMPLETED))
                .build();
        return new RequestHandler() {
            @Override
            public Task onGetTask(TaskQueryParams params, ServerCallContext context) throws A2AError {
                return task;
            }

            @Override
            public ListTasksResult onListTasks(ListTasksParams params, ServerCallContext context) {
                return new ListTasksResult(List.of(task));
            }

            @Override
            public Task onCancelTask(CancelTaskParams params, ServerCallContext context) throws A2AError {
                return task;
            }

            @Override
            public EventKind onMessageSend(MessageSendParams params, ServerCallContext context) throws A2AError {
                return task;
            }

            @Override
            public Flow.Publisher<StreamingEventKind> onMessageSendStream(MessageSendParams params,
                    ServerCallContext context) throws A2AError {
                return subscriber -> {
                    subscriber.onSubscribe(new Flow.Subscription() {
                        @Override
                        public void request(long n) {
                            subscriber.onComplete();
                        }

                        @Override
                        public void cancel() {
                        }
                    });
                };
            }

            @Override
            public TaskPushNotificationConfig onCreateTaskPushNotificationConfig(
                    TaskPushNotificationConfig params, ServerCallContext context) throws A2AError {
                return params;
            }

            @Override
            public TaskPushNotificationConfig onGetTaskPushNotificationConfig(
                    GetTaskPushNotificationConfigParams params, ServerCallContext context) throws A2AError {
                throw new A2AError(-32603, "not found", null);
            }

            @Override
            public Flow.Publisher<StreamingEventKind> onSubscribeToTask(TaskIdParams params,
                    ServerCallContext context) {
                return subscriber -> subscriber.onComplete();
            }

            @Override
            public ListTaskPushNotificationConfigsResult onListTaskPushNotificationConfigs(
                    ListTaskPushNotificationConfigsParams params, ServerCallContext context) {
                return new ListTaskPushNotificationConfigsResult(List.of());
            }

            @Override
            public void onDeleteTaskPushNotificationConfig(DeleteTaskPushNotificationConfigParams params,
                    ServerCallContext context) {
            }

            @Override
            public void authorizeTaskAccess(String requestedTaskId, ServerCallContext context,
                    org.a2aproject.sdk.server.auth.TaskOperation operation) {
            }
        };
    }
}
