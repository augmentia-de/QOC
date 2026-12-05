package de.augmentia.oc.engine.runtime.tool.mcp;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.port.world.ProcessRunner;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpStdioClientTest {

    @Test
    void requestIdRoundTrips() {
        String request = McpJsonRpc.request(7, "tools/call", JsonValue.of(Map.of()));
        assertThat(McpJsonRpc.requestId(request)).isEqualTo(7);
        assertThat(McpJsonRpc.id(Json.parse("{\"id\":-1}").valueOrNull())).isEqualTo(-1);
        assertThat(McpJsonRpc.id(Json.parse("{\"method\":\"notify\"}").valueOrNull())).isEqualTo(-1);
    }

    @Test
    void exchangeSkipsNotificationsAndMatchesResponseId() {
        EchoHandle handle = new EchoHandle();
        McpStdioClient client = new McpStdioClient(new FixedRunner(handle), localConfig());

        JsonValue result = client.call("ping", JsonValue.of(Map.of()));

        assertThat(result).isInstanceOf(JsonValue.Obj.class);
        assertThat(handle.writes).hasSize(1);
        assertThat(handle.writes.getFirst()).contains("\"method\":\"tools/call\"");
    }

    @Test
    void parallelCallsRemainIdCorrelated() throws Exception {
        EchoHandle handle = new EchoHandle();
        McpStdioClient client = new McpStdioClient(new FixedRunner(handle), localConfig());

        Thread first = Thread.ofVirtual().start(() -> client.call("a", JsonValue.of(Map.of())));
        Thread second = Thread.ofVirtual().start(() -> client.call("b", JsonValue.of(Map.of())));
        first.join(5_000);
        second.join(5_000);

        assertThat(first.isAlive()).isFalse();
        assertThat(second.isAlive()).isFalse();
        assertThat(handle.writes).hasSize(2);
        assertThat(handle.responses).containsExactlyInAnyOrder("a", "b");
    }

    private static McpServerConfig.Local localConfig() {
        return new McpServerConfig.Local("test", List.of("test"), "", Map.of(),
                false, false, 1_000, 1_000, 5_000);
    }

    private static final class FixedRunner implements ProcessRunner {
        private final Handle handle;

        private FixedRunner(Handle handle) {
            this.handle = handle;
        }

        @Override public Handle start(ProcessSpec spec) { return handle; }

        @Override public Exit run(ProcessSpec spec, java.time.Duration timeout) {
            return new Exit(0, "", "", false);
        }
    }

    private static final class EchoHandle implements ProcessRunner.Handle {
        private final StringBuilder output = new StringBuilder();
        private final List<String> writes = new java.util.ArrayList<>();
        private final List<String> responses = new java.util.ArrayList<>();

        @Override
        public synchronized void write(String stdin) {
            String request = stdin.strip();
            writes.add(request);
            int id = McpJsonRpc.requestId(request);
            String method = method(request);
            if ("tools/call".equals(method)) {
                String name = toolName(request);
                responses.add(name);
                output.append("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n");
                output.append("{\"jsonrpc\":\"2.0\",\"id\":")
                        .append(id)
                        .append(",\"result\":{\"content\":[],\"name\":\"")
                        .append(name)
                        .append("\"}}\n");
            } else {
                output.append("{\"jsonrpc\":\"2.0\",\"id\":")
                        .append(id)
                        .append(",\"result\":{\"tools\":[]}}\n");
            }
        }

        private static String method(String request) {
            JsonValue value = Json.parse(request).valueOrNull();
            return value instanceof JsonValue.Obj object
                    && object.values().get("method") instanceof JsonValue.Str str ? str.value() : "";
        }

        private static String toolName(String request) {
            JsonValue value = Json.parse(request).valueOrNull();
            if (value instanceof JsonValue.Obj object
                    && object.values().get("params") instanceof JsonValue.Obj params
                    && params.values().get("name") instanceof JsonValue.Str str) {
                return str.value();
            }
            return "";
        }

        @Override public synchronized String output() { return output.toString(); }
        @Override public Option<Integer> exitCode() { return Option.none(); }
        @Override public void kill() { }
        @Override public void close() { }
    }
}
