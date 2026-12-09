package de.augmentia.oc.engine.adapter.langchain4j.mcp;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.runtime.tool.mcp.McpPrompt;
import de.augmentia.oc.engine.runtime.tool.mcp.McpRegistrar;
import de.augmentia.oc.engine.runtime.tool.mcp.McpResource;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.mcp.client.McpBlobResourceContents;
import dev.langchain4j.mcp.client.McpPromptArgument;
import dev.langchain4j.mcp.client.McpReadResourceResult;
import dev.langchain4j.mcp.client.McpResourceTemplate;
import dev.langchain4j.mcp.client.McpTextResourceContents;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import dev.langchain4j.service.tool.ToolExecutionResult;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jMcpClientTest {

    private static dev.langchain4j.mcp.client.McpClient delegate(
            Map<String, Function<Object[], Object>> handlers, List<String> calls) {
        return (dev.langchain4j.mcp.client.McpClient) Proxy.newProxyInstance(
                LangChain4jMcpClientTest.class.getClassLoader(),
                new Class<?>[]{dev.langchain4j.mcp.client.McpClient.class},
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    Function<Object[], Object> handler = handlers.get(method.getName());
                    if (handler != null) return handler.apply(args);
                    Class<?> type = method.getReturnType();
                    if (type == List.class) return List.of();
                    if (type == String.class) return method.getName();
                    if (type == long.class) return 0L;
                    if (type == boolean.class) return false;
                    return null;
                });
    }

    @Test
    void callMapsToolExecutionResultToMcpJson() {
        dev.langchain4j.mcp.client.McpClient lc = delegate(Map.of(
                "executeTool", args -> ToolExecutionResult.builder()
                        .resultText("file content")
                        .isError(false)
                        .build()), new ArrayList<>());
        LangChain4jMcpClient client = new LangChain4jMcpClient("srv", lc);

        JsonValue result = client.call("read", JsonValue.of(Map.of("path", JsonValue.of("a.txt"))));

        JsonValue.Obj object = (JsonValue.Obj) result;
        assertThat(object.values().get("isError")).isEqualTo(JsonValue.of(false));
        JsonValue.Arr content = (JsonValue.Arr) object.values().get("content");
        assertThat(content.values()).hasSize(1);
        assertThat(((JsonValue.Obj) content.values().getFirst()).values().get("text"))
                .isEqualTo(JsonValue.of("file content"));
    }

    @Test
    void listToolsMapsSpecificationsToQocSchema() {
        ToolSpecification specification = ToolSpecification.builder()
                .name("read")
                .description("reads a file")
                .parameters(JsonObjectSchema.builder()
                        .addProperty("path", new JsonStringSchema())
                        .required("path")
                        .build())
                .build();
        dev.langchain4j.mcp.client.McpClient lc = delegate(Map.of(
                "listTools", args -> List.of(specification)), new ArrayList<>());

        List<McpRegistrar.McpToolSpec> tools = new LangChain4jMcpClient("srv", lc).listTools();

        assertThat(tools).hasSize(1);
        assertThat(tools.getFirst().name()).isEqualTo("read");
        assertThat(tools.getFirst().inputSchema()).isInstanceOf(
                de.augmentia.oc.engine.core.json.Schema.Obj.class);
    }

    @Test
    void resourcesTemplatesAndPromptsAreMapped() {
        Map<String, Function<Object[], Object>> handlers = new HashMap<>();
        handlers.put("listResources", args -> List.of(
                new dev.langchain4j.mcp.client.McpResource("file:///a.txt", "a", "desc", "text/plain")));
        handlers.put("listResourceTemplates", args -> List.of(
                new McpResourceTemplate("file:///{path}", "template", "desc", "text/plain")));
        handlers.put("readResource", args -> new McpReadResourceResult(List.of(
                new McpTextResourceContents("file:///a.txt", "hello", "text/plain"),
                McpBlobResourceContents.create("file:///b.bin", "payload"))));
        handlers.put("listPrompts", args -> List.of(
                new dev.langchain4j.mcp.client.McpPrompt("summarize", "summary",
                        List.of(new McpPromptArgument("text", "input", true)))));
        LangChain4jMcpClient client = new LangChain4jMcpClient("srv", delegate(handlers, new ArrayList<>()));

        List<McpResource.Resource> resources = client.listResources();
        assertThat(resources).hasSize(1);
        assertThat(resources.getFirst().server()).isEqualTo("srv");
        assertThat(resources.getFirst().uri()).isEqualTo("file:///a.txt");

        assertThat(client.listResourceTemplates()).hasSize(1);

        List<McpResource.Content> contents = client.readResource("file:///a.txt");
        assertThat(contents).hasSize(2);
        assertThat(contents.get(0).text()).isEqualTo("hello");
        assertThat(contents.get(1).blob()).isEqualTo("payload");

        List<McpPrompt.Prompt> prompts = client.listPrompts();
        assertThat(prompts).hasSize(1);
        assertThat(prompts.getFirst().arguments().getFirst().required()).isTrue();
    }

    @Test
    void lifecycleMethodsDelegate() {
        List<String> calls = new ArrayList<>();
        LangChain4jMcpClient client = new LangChain4jMcpClient("srv", delegate(Map.of(), calls));

        client.subscribe("file:///a");
        client.unsubscribe("file:///a");
        client.close();

        assertThat(calls).contains("subscribeToResource", "unsubscribeFromResource", "close");
    }
}
