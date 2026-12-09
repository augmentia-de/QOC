package de.augmentia.oc.engine.adapter.langchain4j.mcp;

import de.augmentia.oc.engine.adapter.langchain4j.tools.ToolSpecifications;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.runtime.tool.mcp.McpClient;
import de.augmentia.oc.engine.runtime.tool.mcp.McpPrompt;
import de.augmentia.oc.engine.runtime.tool.mcp.McpRegistrar;
import de.augmentia.oc.engine.runtime.tool.mcp.McpResource;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.mcp.client.McpBlobResourceContents;
import dev.langchain4j.mcp.client.McpPromptArgument;
import dev.langchain4j.mcp.client.McpReadResourceResult;
import dev.langchain4j.mcp.client.McpResourceContents;
import dev.langchain4j.mcp.client.McpTextResourceContents;
import dev.langchain4j.service.tool.ToolExecutionResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * QOC MCP port over the LangChain4j MCP client.
 *
 * <p>The adapter only translates: LC's richer protocol surface (resources,
 * prompts, subscriptions) is projected onto QOC types, and tool results are
 * rendered into the MCP result JSON shape that {@code McpContentMapper}
 * already understands. Permission, bounding and registration stay in QOC.</p>
 */
public final class LangChain4jMcpClient implements McpClient {

    private final String server;
    private final dev.langchain4j.mcp.client.McpClient delegate;

    public LangChain4jMcpClient(String server, dev.langchain4j.mcp.client.McpClient delegate) {
        if (delegate == null) throw new IllegalArgumentException("delegate must not be null");
        this.server = server == null ? "" : server;
        this.delegate = delegate;
    }

    @Override
    public JsonValue call(String toolName, JsonValue arguments) {
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("toolName must not be blank");
        }
        ToolExecutionResult result = delegate.executeTool(ToolExecutionRequest.builder()
                .name(toolName)
                .arguments(Json.encode(arguments == null ? JsonValue.of(Map.of()) : arguments))
                .build());
        Map<String, JsonValue> payload = new LinkedHashMap<>();
        payload.put("content", JsonValue.of(content(result)));
        payload.put("isError", JsonValue.of(result.isError()));
        return JsonValue.of(payload);
    }

    @Override
    public List<McpRegistrar.McpToolSpec> listTools() {
        List<McpRegistrar.McpToolSpec> tools = new ArrayList<>();
        for (ToolSpecification specification : delegate.listTools()) {
            tools.add(new McpRegistrar.McpToolSpec(specification.name(), specification.description(),
                    ToolSpecifications.toSchema(specification.parameters())));
        }
        return List.copyOf(tools);
    }

    @Override
    public List<McpResource.Resource> listResources() {
        List<McpResource.Resource> resources = new ArrayList<>();
        for (dev.langchain4j.mcp.client.McpResource resource : delegate.listResources()) {
            resources.add(new McpResource.Resource(server, resource.uri(), resource.name(),
                    resource.description(), resource.mimeType()));
        }
        return List.copyOf(resources);
    }

    @Override
    public List<McpResource.Template> listResourceTemplates() {
        List<McpResource.Template> templates = new ArrayList<>();
        for (dev.langchain4j.mcp.client.McpResourceTemplate template : delegate.listResourceTemplates()) {
            templates.add(new McpResource.Template(server, template.uriTemplate(), template.name(),
                    template.description(), template.mimeType()));
        }
        return List.copyOf(templates);
    }

    @Override
    public List<McpResource.Content> readResource(String uri) {
        McpReadResourceResult result = delegate.readResource(uri);
        List<McpResource.Content> contents = new ArrayList<>();
        for (McpResourceContents content : result.contents()) {
            if (content instanceof McpTextResourceContents text) {
                contents.add(new McpResource.Content(text.uri(), text.mimeType(), text.text(), ""));
            } else if (content instanceof McpBlobResourceContents blob) {
                contents.add(new McpResource.Content(blob.uri(), blob.mimeType(), "", blob.blob()));
            }
        }
        return List.copyOf(contents);
    }

    @Override
    public List<McpPrompt.Prompt> listPrompts() {
        List<McpPrompt.Prompt> prompts = new ArrayList<>();
        for (dev.langchain4j.mcp.client.McpPrompt prompt : delegate.listPrompts()) {
            List<McpPrompt.Argument> arguments = new ArrayList<>();
            for (McpPromptArgument argument : prompt.arguments()) {
                arguments.add(new McpPrompt.Argument(argument.name(), argument.description(),
                        argument.required()));
            }
            prompts.add(new McpPrompt.Prompt(prompt.name(), prompt.description(), arguments));
        }
        return List.copyOf(prompts);
    }

    @Override
    public void subscribe(String uri) {
        delegate.subscribeToResource(uri);
    }

    @Override
    public void unsubscribe(String uri) {
        delegate.unsubscribeFromResource(uri);
    }

    @Override
    public void close() {
        try {
            delegate.close();
        } catch (Exception e) {
            java.util.logging.Logger.getLogger(LangChain4jMcpClient.class.getName())
                    .warning("failed to close MCP client '" + server + "': " + e.getMessage());
        }
    }

    private static List<JsonValue> content(ToolExecutionResult result) {
        List<JsonValue> items = new ArrayList<>();
        if (result.resultContents() != null) {
            for (Content content : result.resultContents()) {
                if (content instanceof TextContent text) {
                    items.add(JsonValue.of(Map.of(
                            "type", JsonValue.of("text"),
                            "text", JsonValue.of(text.text()))));
                } else if (content instanceof ImageContent image) {
                    items.add(JsonValue.of(Map.of(
                            "type", JsonValue.of("image"),
                            "data", JsonValue.of(image.image().base64Data()),
                            "mimeType", JsonValue.of(image.image().mimeType()))));
                }
            }
        }
        if (items.isEmpty() && result.resultText() != null) {
            items.add(JsonValue.of(Map.of(
                    "type", JsonValue.of("text"),
                    "text", JsonValue.of(result.resultText()))));
        }
        return List.copyOf(items);
    }
}
