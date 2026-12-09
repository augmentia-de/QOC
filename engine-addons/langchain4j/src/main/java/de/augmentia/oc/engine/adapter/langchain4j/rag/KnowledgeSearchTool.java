package de.augmentia.oc.engine.adapter.langchain4j.rag;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.RetrievedChunk;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.core.port.world.DocumentRetrieval;

import java.util.List;
import java.util.Map;

/**
 * QOC tool {@code knowledge_search}: retrieves chunks through the knowledge
 * port and returns them bounded. Permission, journal and data policy are
 * applied by {@code ToolRuntime}, exactly like for every other tool.
 */
public final class KnowledgeSearchTool {

    public static final String TOOL_NAME = "knowledge_search";
    public static final int DEFAULT_TOP_K = 5;
    public static final int MAX_TOP_K = 20;
    public static final int MAX_OUTPUT_CHARS = 8_000;

    private KnowledgeSearchTool() {
    }

    public static ToolDefinition definition(DocumentRetrieval retrieval) {
        return new ToolDefinition(new ToolName(TOOL_NAME),
                "Searches the project knowledge base and returns the most relevant document "
                        + "chunks for a query. Use it before answering questions about ingested "
                        + "documents.",
                Schema.obj(Map.of(
                        "query", Schema.str(),
                        "top_k", Schema.opt(Schema.intg()))),
                Option.none(),
                (input, context) -> execute(retrieval, input),
                ToolOptions.defaults());
    }

    static ToolOutcome execute(DocumentRetrieval retrieval, JsonValue input) {
        if (retrieval == null) return new ToolOutcome.Unavailable("no knowledge base configured");
        if (!(input instanceof JsonValue.Obj object)) {
            return new ToolOutcome.InvalidArgument("expected an object with a 'query' field");
        }
        String query = object.values().get("query") instanceof JsonValue.Str str ? str.value() : null;
        if (query == null || query.isBlank()) {
            return new ToolOutcome.InvalidArgument("'query' must be a non-empty string");
        }
        int topK = topK(object.values().get("top_k"));
        try {
            List<RetrievedChunk> chunks = retrieval.retrieve(query, topK);
            if (chunks == null || chunks.isEmpty()) {
                return new ToolOutcome.Empty("no matching documents for: " + query);
            }
            return new ToolOutcome.Ok(ToolResult.of(render(chunks)));
        } catch (RuntimeException e) {
            return new ToolOutcome.Unavailable("knowledge search failed: " + e.getMessage());
        }
    }

    private static int topK(JsonValue value) {
        if (value instanceof JsonValue.Num number) {
            int topK = number.value().intValue();
            if (topK <= 0) return DEFAULT_TOP_K;
            return Math.min(topK, MAX_TOP_K);
        }
        return DEFAULT_TOP_K;
    }

    /** Renders chunks with source and score, bounded to {@link #MAX_OUTPUT_CHARS}. */
    static String render(List<RetrievedChunk> chunks) {
        StringBuilder builder = new StringBuilder();
        for (RetrievedChunk chunk : chunks) {
            if (builder.length() >= MAX_OUTPUT_CHARS) break;
            builder.append("[").append(chunk.source()).append("] score=")
                    .append(String.format(java.util.Locale.ROOT, "%.3f", chunk.score()))
                    .append('\n').append(chunk.text()).append("\n\n");
        }
        String rendered = builder.toString().trim();
        if (rendered.length() > MAX_OUTPUT_CHARS) {
            return rendered.substring(0, MAX_OUTPUT_CHARS) + "…[truncated]";
        }
        return rendered;
    }
}
