package de.augmentia.oc.engine.runtime.tool.mcp;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

class McpResourceUpdatesTest {

    private static final McpServerConfig.Local SERVER = new McpServerConfig.Local(
            "srv", List.of("fake-server"), "", Map.of(), false, false, 1000, 1000, 1000);

    @Test
    void deliversResourceUpdatesFromConnectedClients() {
        List<Consumer<String>> listeners = new ArrayList<>();
        McpClient fake = new McpClient() {
            @Override
            public JsonValue call(String toolName, JsonValue arguments) {
                return JsonValue.of(Map.of());
            }

            @Override
            public void onResourceUpdated(Consumer<String> listener) {
                listeners.add(listener);
            }
        };
        McpServerManager manager = new McpServerManager(new ToolRegistry(), null, null,
                Option.none(), config -> fake);
        List<McpResourceUpdate> updates = new ArrayList<>();
        manager.onResourceUpdates(updates::add);

        manager.add(SERVER);
        assertThat(listeners).hasSize(1);
        listeners.getFirst().accept("file:///a.txt");

        assertThat(updates).containsExactly(new McpResourceUpdate("srv", "file:///a.txt"));
    }

    @Test
    void subscribeForwardsToTheConnectedClient() {
        List<String> subscribed = new ArrayList<>();
        McpClient fake = new McpClient() {
            @Override
            public JsonValue call(String toolName, JsonValue arguments) {
                return JsonValue.of(Map.of());
            }

            @Override
            public void subscribe(String uri) {
                subscribed.add(uri);
            }
        };
        McpServerManager manager = new McpServerManager(new ToolRegistry(), null, null,
                Option.none(), config -> fake);
        manager.add(SERVER);

        manager.subscribeResource("srv", "file:///a.txt");
        manager.subscribeResource("missing", "file:///b.txt");

        assertThat(subscribed).containsExactly("file:///a.txt");
    }

    @Test
    void updateSerializesToLiveEventJson() {
        String json = new McpResourceUpdate("srv", "file:///a.txt").toJson();

        assertThat(json).contains("McpResourceUpdated").contains("srv").contains("file:///a.txt");
    }
}
