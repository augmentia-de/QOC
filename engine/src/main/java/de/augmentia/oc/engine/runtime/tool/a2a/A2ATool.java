package de.augmentia.oc.engine.runtime.tool.a2a;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.model.ToolName;
import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.transport.spi.interceptors.ClientCallContext;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.DataPart;
import org.a2aproject.sdk.spec.FilePart;
import org.a2aproject.sdk.spec.FileWithUri;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TextPart;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Exposes a remote A2A agent as a QOC tool.
 *
 * <p>The tool blocks until the remote A2A agent has produced a final
 * {@link Message} or {@link Task}. Remote text, data and file parts are mapped
 * into the tool result so the model can consume them like any other tool output.</p>
 */
public final class A2ATool {
    private static final Logger LOG = Logger.getLogger(A2ATool.class.getName());

    private A2ATool() {
    }

    public static ToolDefinition definition(AgentCard card, Client client, String toolName) {
        return definition(card, client, toolName, Map.of(), List.of(), List.of(), false);
    }

    public static ToolDefinition definition(AgentCard card, Client client, String toolName, Map<String, String> headers) {
        return definition(card, client, toolName, headers, List.of(), List.of(), false);
    }

    public static ToolDefinition definition(AgentCard card, Client client, String toolName,
                                           Map<String, String> headers, List<String> allowedHosts,
                                           List<String> allowedIps, boolean tlsRequired) {
        Map<String, String> h = headers == null ? Map.of() : headers;
        List<String> hosts = allowedHosts == null ? List.of() : allowedHosts;
        List<String> ips = allowedIps == null ? List.of() : allowedIps;
        String name = toolName == null || toolName.isBlank()
                ? "a2a_" + normalize(card.name())
                : normalize(toolName);
        String description = card.description() == null
                ? "Call A2A agent " + card.name()
                : card.description();
        if (card.skills() != null && !card.skills().isEmpty()) {
            StringBuilder sb = new StringBuilder(description);
            sb.append(" Skills: ");
            for (int i = 0; i < card.skills().size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(card.skills().get(i).name());
            }
            sb.append('.');
            description = sb.toString();
        }
        Schema schema = Schema.object(Map.of(
                "message", Schema.object(Map.of("text", Schema.string()), false),
                "text", Schema.string(),
                "skill", Schema.string(),
                "context_id", Schema.optional(Schema.string()),
                "task_id", Schema.optional(Schema.string())
        ), false);
        Map<String, String> finalHeaders = h;
        return new ToolDefinition(new ToolName(name), description, schema, Option.none(),
                (input, context) -> execute(card, client, input, finalHeaders, hosts, ips, tlsRequired, context), ToolOptions.defaults());
    }

    private static ToolOutcome execute(AgentCard card, Client client, JsonValue input, Map<String, String> headers,
                                      List<String> allowedHosts, List<String> allowedIps, boolean tlsRequired,
                                      de.augmentia.oc.engine.core.contract.tool.ToolContext context) {
        try {
            String targetUrl = card.url();
            if (targetUrl == null || targetUrl.isBlank()) {
                if (card.supportedInterfaces() != null && !card.supportedInterfaces().isEmpty()) {
                    targetUrl = card.supportedInterfaces().getFirst().url();
                }
            }
            String egressError = A2AEgress.check(targetUrl, allowedHosts, allowedIps, tlsRequired);
            if (egressError != null) return failure("egress_blocked", egressError);
            String text = extractText(input);
            String skill = extractSkill(input);
            if (text == null || text.isBlank()) {
                text = Json.encode(input);
            }
            if (skill != null && !skill.isBlank()) {
                text = "[" + skill + "] " + text;
            }
            Message message = buildMessage(text, extractString(input, "context_id"), extractString(input, "task_id"));
            List<Object> results = new ArrayList<>();
            Map<String, Object> turnMetadata = new LinkedHashMap<>();
            Throwable[] error = new Throwable[1];
            Map<String, String> effectiveHeaders = new java.util.LinkedHashMap<>(headers == null ? Map.of() : headers);
            if (context != null && context.toolTokenService() != null && context.toolTokenService().isEnabled()
                    && context.principal() != null && !"anonymous".equals(context.principal().id())) {
                String bearer = context.toolTokenService().issue(context.principal(), "a2a",
                        context.sessionId().value(), java.util.List.of(), 60);
                if (bearer != null && !bearer.isBlank()) {
                    effectiveHeaders.put("Authorization", "Bearer " + bearer);
                }
            } else if (context != null && context.principal() != null
                    && context.principal().accessToken() != null && !context.principal().accessToken().isBlank()) {
                effectiveHeaders.put("Authorization", "Bearer " + context.principal().accessToken());
            }
            ClientCallContext callContext = effectiveHeaders.isEmpty()
                    ? null
                    : new ClientCallContext(Map.of(), effectiveHeaders);
            client.sendMessage(message,
                    List.of((java.util.function.BiConsumer<ClientEvent, AgentCard>) (event, agentCard) -> collect(event, results, turnMetadata)),
                    throwable -> error[0] = throwable,
                    callContext);
            if (error[0] != null) {
                return failure("a2a_error", messageOf(error[0]));
            }
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("agent", card.name());
            if (skill != null && !skill.isBlank()) meta.put("skill", skill);
            meta.putAll(turnMetadata);
            return new ToolOutcome.Ok(new ToolResult(Option.none(), toContent(results), meta));
        } catch (Exception e) {
            LOG.warning("A2A tool failed: " + e.getMessage());
            return failure("a2a_error", messageOf(e));
        }
    }

    private static void collect(ClientEvent event, List<Object> results) {
        collect(event, results, new LinkedHashMap<>());
    }

    private static void collect(ClientEvent event, List<Object> results, Map<String, Object> turnMetadata) {
        if (event instanceof MessageEvent messageEvent) {
            addMessage(messageEvent.getMessage(), results);
            remember(messageEvent.getMessage() == null ? null : messageEvent.getMessage().contextId(),
                    messageEvent.getMessage() == null ? null : messageEvent.getMessage().taskId(),
                    null, turnMetadata);
        } else if (event instanceof TaskEvent taskEvent) {
            addTask(taskEvent.getTask(), results);
            rememberTask(taskEvent.getTask(), turnMetadata);
        } else if (event instanceof TaskUpdateEvent updateEvent) {
            addTask(updateEvent.getTask(), results);
            rememberTask(updateEvent.getTask(), turnMetadata);
        }
    }

    private static void rememberTask(Task task, Map<String, Object> turnMetadata) {
        if (task == null) return;
        remember(task.contextId(), task.id(),
                task.status() == null || task.status().state() == null
                        ? null : task.status().state().name(),
                turnMetadata);
    }

    private static void remember(String contextId, String taskId, String taskState,
                                 Map<String, Object> turnMetadata) {
        if (contextId != null && !contextId.isBlank()) turnMetadata.put("context_id", contextId);
        if (taskId != null && !taskId.isBlank()) turnMetadata.put("task_id", taskId);
        if (taskState != null && !taskState.isBlank()) turnMetadata.put("task_state", taskState);
    }

    /** Builds the outgoing message; context/task ids continue a remote conversation. */
    static Message buildMessage(String text, String contextId, String taskId) {
        Message.Builder builder = Message.builder(A2A.toUserMessage(text));
        if (contextId != null && !contextId.isBlank()) builder.contextId(contextId);
        if (taskId != null && !taskId.isBlank()) builder.taskId(taskId);
        return builder.build();
    }

    private static String extractString(JsonValue input, String key) {
        if (!(input instanceof JsonValue.Obj obj)) return null;
        return obj.values().get(key) instanceof JsonValue.Str str ? str.value() : null;
    }

    private static void addTask(Task task, List<Object> results) {
        if (task == null) return;
        if (task.status() != null) addMessage(task.status().message(), results);
        if (task.artifacts() != null) {
            for (Artifact artifact : task.artifacts()) addParts(artifact.parts(), results);
        }
    }

    private static void addMessage(Message message, List<Object> results) {
        if (message == null) return;
        addParts(message.parts(), results);
    }

    private static void addParts(List<Part<?>> parts, List<Object> results) {
        if (parts == null) return;
        for (Part<?> part : parts) {
            if (part instanceof TextPart tp && tp.text() != null && !tp.text().isBlank()) {
                results.add(tp.text());
            } else if (part instanceof DataPart dp) {
                results.add(dp.data());
            } else if (part instanceof FilePart fp && fp.file() != null) {
                String info = "file:" + fp.file().name() + " (" + fp.file().mimeType() + ")";
                if (fp.file() instanceof FileWithUri fwu) info += " @ " + fwu.uri();
                results.add(info);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<ToolContent> toContent(List<Object> results) {
        List<ToolContent> content = new ArrayList<>();
        for (Object r : results) {
            if (r instanceof String s) {
                content.add(new ToolContent.TextItem(s));
            } else if (r instanceof Map m) {
                content.add(new ToolContent.TextItem(Json.encode(JsonValue.of(m))));
            } else if (r != null) {
                content.add(new ToolContent.TextItem(String.valueOf(r)));
            }
        }
        if (content.isEmpty()) content.add(new ToolContent.TextItem("OK"));
        return content;
    }

    @SuppressWarnings("unchecked")
    private static String joinResults(List<Object> results) {
        List<String> strings = new ArrayList<>();
        for (Object r : results) {
            if (r instanceof String s) strings.add(s);
            else if (r instanceof Map m) strings.add(Json.encode(JsonValue.of(m)));
            else if (r != null) strings.add(String.valueOf(r));
        }
        return strings.isEmpty() ? "OK" : String.join("\n", strings);
    }

    private static String extractText(JsonValue input) {
        if (!(input instanceof JsonValue.Obj obj)) return null;
        if (obj.values().get("text") instanceof JsonValue.Str s) return s.value();
        if (obj.values().get("message") instanceof JsonValue.Obj m) {
            if (m.values().get("text") instanceof JsonValue.Str s) return s.value();
        }
        return null;
    }

    private static String extractSkill(JsonValue input) {
        if (!(input instanceof JsonValue.Obj obj)) return null;
        if (obj.values().get("skill") instanceof JsonValue.Str s) return s.value();
        return null;
    }

    private static String messageOf(Throwable throwable) {
        if (throwable.getMessage() != null && !throwable.getMessage().isBlank()) {
            return throwable.getMessage();
        }
        return throwable.getClass().getSimpleName();
    }

    private static String normalize(String value) {
        if (value == null) return "agent";
        return value.replaceAll("[^A-Za-z0-9_-]", "_").toLowerCase();
    }

    private static ToolOutcome failure(String type, String message) {
        return new ToolOutcome.Failed(new SessionError.ToolExecutionError(type, message));
    }
}
