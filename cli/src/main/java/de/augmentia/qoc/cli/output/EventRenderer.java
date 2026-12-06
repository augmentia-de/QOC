package de.augmentia.qoc.cli.output;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.PrintStream;
import java.util.Iterator;
import java.util.Map;

/**
 * Renders workflow/model events and final prompt results for the CLI.
 *
 * <p>The same event stream can be rendered as legacy text, a Claude-Code-like
 * terminal view, JSON, JSONL, or Markdown. Text always goes to stdout;
 * diagnostics, tool/subagent lines and finish metadata go to stderr.</p>
 */
public final class EventRenderer {

    private static final String RESET = "\u001B[0m";
    private static final String CYAN = "\u001B[36m";
    private static final String GRAY = "\u001B[90m";
    private static final String GREEN = "\u001B[32m";
    private static final String RED = "\u001B[31m";
    private static final String YELLOW = "\u001B[33m";
    private static final String MAGENTA = "\u001B[35m";

    private final PrintStream out;
    private final PrintStream err;
    private final ObjectMapper mapper;
    private final RenderOptions options;
    private final OutputFormat format;

    private boolean textSeen;
    private boolean thinkingOpen;

    public EventRenderer(PrintStream out, PrintStream err, RenderOptions options) {
        this(out, err, options, new ObjectMapper());
    }

    public EventRenderer(PrintStream out, PrintStream err, RenderOptions options, ObjectMapper mapper) {
        this.out = out;
        this.err = err;
        this.options = options;
        this.mapper = mapper;
        this.format = options.resolvedFormat();
    }

    public OutputFormat format() {
        return format;
    }

    public boolean hasSeenText() {
        return textSeen;
    }

    /** Resets per-turn state while keeping the stream renderer. */
    public void beginTurn() {
        textSeen = false;
        thinkingOpen = false;
    }

    public void onEvent(JsonNode event) {
        if (event == null || event.isNull()) return;
        if (format == OutputFormat.JSONL) {
            emitJsonLine(event);
            return;
        }
        if (format == OutputFormat.JSON) return;
        if (options.quiet()) return;
        switch (format) {
            case TEXT -> renderText(event);
            case MARKDOWN -> renderMarkdown(event);
            default -> renderRich(event);
        }
    }

    /**
     * Prints the final result. For text modes, the text is printed only when no
     * TextDelta already streamed it; metadata goes to stderr.
     */
    public void finish(JsonNode result, String sessionId) {
        if (result == null) result = mapper.createObjectNode();
        switch (format) {
            case JSON -> out.println(result.toPrettyString());
            case JSONL -> emitResultLine(result);
            default -> {
                if (!textSeen) {
                    String text = result.path("text").asText("");
                    if (!text.isEmpty()) out.println(text);
                }
                if (!options.quiet()) {
                    String finish = result.path("finish").asText("");
                    long input = result.path("inputTokens").asLong(0);
                    long output = result.path("outputTokens").asLong(0);
                    String suffix = sessionId == null || sessionId.isBlank() ? "" : " session=" + sessionId;
                    err.println(color(GRAY, "[finish=" + finish + " input=" + input
                            + " output=" + output + suffix + "]"));
                }
            }
        }
    }

    public void printJson(JsonNode value) {
        if (value == null) {
            out.println("null");
            return;
        }
        if (format == OutputFormat.JSONL) {
            emitJsonLine(value);
        } else {
            out.println(value.toPrettyString());
        }
    }

    public void printJsonArray(JsonNode value) {
        if (value == null) {
            printJson(null);
            return;
        }
        if (format == OutputFormat.JSONL && value.isArray()) {
            for (JsonNode item : value) emitJsonLine(item);
        } else {
            printJson(value);
        }
    }

    private void emitJsonLine(JsonNode value) {
        try {
            out.println(mapper.writeValueAsString(value));
        } catch (Exception e) {
            out.println("{\"type\":\"error\",\"message\":\"cannot encode event\"}");
        }
    }

    private void emitResultLine(JsonNode result) {
        ObjectNode line = mapper.createObjectNode();
        line.put("type", "result");
        Iterator<Map.Entry<String, JsonNode>> fields = result.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            if (!"type".equals(entry.getKey())) line.set(entry.getKey(), entry.getValue());
        }
        emitJsonLine(line);
    }

    // ------------------------------------------------------------------
    // legacy text
    // ------------------------------------------------------------------

    private void renderText(JsonNode event) {
        String type = event.path("_type").asText("");
        switch (type) {
            case "TextDelta" -> {
                out.print(event.path("text").asText(""));
                textSeen = true;
            }
            case "TextEnded" -> out.println();
            case "ReasoningStarted" -> {
                if (options.showThinking()) err.println("[thinking]");
            }
            case "ReasoningDelta" -> {
                if (options.showThinking()) err.print(event.path("text").asText(""));
            }
            case "ReasoningEnded" -> {
                if (options.showThinking()) err.println();
            }
            case "ToolInputStarted" -> {
                if (options.showToolInput()) err.println("[tool input]");
            }
            case "ToolInputDelta" -> {
                if (options.showToolInput()) err.print(event.path("text").asText(""));
            }
            case "ToolInputEnded" -> {
                if (options.showToolInput()) err.println();
            }
            case "TextStarted" -> {
                // no-op
            }
            case "Finished" -> {
                if (options.verbose()) {
                    err.println("[finished] " + event.path("reason").asText(""));
                }
            }
            case "LlmRequest", "LlmResponse" -> {
                if (options.showLlm()) {
                    err.println("[llm] " + type + ": "
                            + oneLine(truncate(event.path("body").asText(""), 200)));
                }
            }
            case "ToolCallRequested" -> {
                err.println("[tool] " + event.path("name").asText(""));
                if (options.showToolInput() && event.has("input")) {
                    err.println("[tool input] " + event.path("input").toString());
                }
            }
            case "ToolResultProvided" -> {
                String text = toolResultText(event);
                if (!text.isBlank()) {
                    err.println("[tool result] " + oneLine(truncate(text)));
                }
            }
            case "ToolFailed" -> err.println("[error] " + event.path("message").asText(""));
            case "ProviderFailed" -> err.println("[error] " + event.path("message").asText(""));
            case "RetryScheduled" -> err.println("[retry] attempt " + event.path("attempt").asInt()
                    + " in " + event.path("delay").asText(""));
            case "SubagentStarted" -> err.println("[subagent] started " + event.path("agent").asText(""));
            case "SubagentFinished" -> err.println("[subagent] " + event.path("state").asText("finished"));
            case "SubagentCancelled" -> err.println("[subagent] cancelled");
            default -> {
                // Ignore unknown events in legacy mode.
            }
        }
    }

    // ------------------------------------------------------------------
    // pretty / plain (Claude-Code-like)
    // ------------------------------------------------------------------

    private void renderRich(JsonNode event) {
        String type = event.path("_type").asText("");
        switch (type) {
            case "TextDelta" -> {
                closeThinking();
                String text = event.path("text").asText("");
                if (!text.isEmpty()) {
                    out.print(text);
                    textSeen = true;
                }
            }
            case "TextEnded" -> out.println();
            case "ReasoningStarted" -> {
                if (options.showThinking() && !thinkingOpen) {
                    if (textSeen) out.println();
                    out.println();
                    out.println(color(MAGENTA, "⏺ Thinking"));
                    thinkingOpen = true;
                }
            }
            case "ReasoningDelta" -> {
                if (options.showThinking()) {
                    if (!thinkingOpen) {
                        out.println();
                        out.println(color(MAGENTA, "⏺ Thinking"));
                        thinkingOpen = true;
                    }
                    out.print(color(GRAY, event.path("text").asText("")));
                }
            }
            case "ReasoningEnded" -> closeThinking();
            case "ToolCallRequested" -> {
                closeThinking();
                out.println();
                String name = event.path("name").asText("");
                String summary = toolSummary(event.path("input"));
                String line = color(CYAN, "⏺ Tool") + "  " + (name.isBlank() ? "unknown" : name);
                if (!summary.isBlank()) line += "  " + color(GRAY, summary);
                out.println(line);
                if (options.showToolInput()) {
                    JsonNode input = event.path("input");
                    if (input != null && !input.isMissingNode() && !input.isNull()) {
                        writeIndentedJson(input, "  ");
                    }
                }
            }
            case "ToolInputStarted" -> {
                // ToolCallRequested usually carries the complete input. The
                // incremental input events are only useful in JSONL/verbose.
                if (options.verbose()) out.println(color(GRAY, "  ↳ tool input"));
            }
            case "ToolInputDelta" -> {
                if (options.verbose()) out.print(color(GRAY, event.path("text").asText("")));
            }
            case "ToolInputEnded" -> {
                if (options.verbose()) out.println();
            }
            case "ToolResultProvided" -> {
                closeThinking();
                String text = truncate(toolResultText(event));
                if (text.isBlank()) text = "ok";
                writeToolBlock(text);
            }
            case "ToolFailed" -> {
                closeThinking();
                err.println(color(RED, "  ✗ tool failed: ") + event.path("message").asText(""));
            }
            case "ProviderFailed" -> {
                closeThinking();
                err.println(color(RED, "  ✗ provider failed: ") + event.path("message").asText(""));
            }
            case "RetryScheduled" -> err.println(color(YELLOW, "  ⟳ retry attempt "
                    + event.path("attempt").asInt() + " in " + event.path("delay").asText("")));
            case "SubagentStarted" -> err.println(color(CYAN, "  ↳ subagent started ")
                    + event.path("agent").asText(""));
            case "SubagentFinished" -> err.println(color(CYAN, "  ↳ subagent ")
                    + event.path("state").asText("finished"));
            case "SubagentCancelled" -> err.println(color(YELLOW, "  ↳ subagent cancelled"));
            case "LlmRequest", "LlmResponse" -> {
                if (options.showLlm()) {
                    String body = event.path("body").asText("");
                    err.println(color(GRAY, "  · " + type + ": " + oneLine(truncate(body, 200))));
                }
            }
            case "Finished" -> {
                if (options.verbose()) {
                    err.println(color(GRAY, "  ✓ finished: " + event.path("reason").asText("")));
                }
            }
            default -> {
                // TextStarted, ToolInput* without verbose, unknown events.
            }
        }
    }

    // ------------------------------------------------------------------
    // markdown
    // ------------------------------------------------------------------

    private void renderMarkdown(JsonNode event) {
        String type = event.path("_type").asText("");
        switch (type) {
            case "TextDelta" -> {
                out.print(event.path("text").asText(""));
                textSeen = true;
            }
            case "TextEnded" -> out.println();
            case "ReasoningStarted" -> {
                if (options.showThinking()) out.println("\n> **Thinking**\n>");
            }
            case "ReasoningDelta" -> {
                if (options.showThinking()) {
                    out.print(event.path("text").asText("").replace("\n", "\n> "));
                }
            }
            case "ReasoningEnded" -> {
                if (options.showThinking()) out.println();
            }
            case "ToolCallRequested" -> {
                out.println();
                out.println("**Tool `" + event.path("name").asText("") + "`**");
                if (options.showToolInput() && event.has("input")) {
                    out.println();
                    out.println("```json");
                    out.println(event.path("input").toPrettyString());
                    out.println("```");
                }
                out.println();
            }
            case "ToolResultProvided" -> {
                String text = truncate(toolResultText(event));
                out.println();
                out.println("```text");
                out.println(text);
                out.println("```");
            }
            case "ToolFailed", "ProviderFailed" ->
                    out.println("\n> **Error:** " + event.path("message").asText(""));
            case "RetryScheduled" -> out.println("\n> **Retry** attempt "
                    + event.path("attempt").asInt() + " in " + event.path("delay").asText(""));
            case "SubagentStarted" -> out.println("\n> **Subagent** started "
                    + event.path("agent").asText(""));
            case "SubagentFinished" -> out.println("\n> **Subagent** "
                    + event.path("state").asText("finished"));
            case "SubagentCancelled" -> out.println("\n> **Subagent** cancelled");
            default -> {
                // Ignore.
            }
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void closeThinking() {
        if (thinkingOpen) {
            out.println();
            thinkingOpen = false;
        }
    }

    private void writeToolBlock(String text) {
        String[] lines = text.split("\\R", -1);
        out.println("  " + color(GREEN, "⎿ ") + lines[0]);
        for (int i = 1; i < lines.length; i++) {
            out.println("    " + lines[i]);
        }
    }

    private void writeIndentedJson(JsonNode value, String indent) {
        try {
            String json = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
            for (String line : json.split("\\R", -1)) out.println(indent + line);
        } catch (Exception e) {
            out.println(indent + value.toString());
        }
    }

    private String toolResultText(JsonNode event) {
        JsonNode outcome = event.path("outcome");
        if (outcome.isTextual()) return outcome.asText("");
        if (outcome.has("text")) return outcome.path("text").asText("");
        if (outcome.has("value")) return outcome.path("value").toString();
        if (outcome.isObject() && outcome.size() > 0) return outcome.toString();
        return "";
    }

    private String toolSummary(JsonNode input) {
        if (input == null || input.isMissingNode() || input.isNull()) return "";
        if (input.isObject()) {
            for (String key : new String[]{"path", "file", "command", "url", "query", "pattern"}) {
                JsonNode value = input.get(key);
                if (value != null && value.isValueNode()) return key + "=" + value.asText();
            }
        }
        String compact = input.toString();
        return compact.length() > 120 ? compact.substring(0, 120) + "…" : compact;
    }

    private String truncate(String text) {
        if (text == null) return "";
        if (options.full()) return text;
        int max = options.maxToolOutput();
        if (max <= 0) return "";
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static String oneLine(String text) {
        return text.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String color(String code, String text) {
        return options.color() && format == OutputFormat.PRETTY ? code + text + RESET : text;
    }
}
