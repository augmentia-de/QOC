package de.augmentia.oc.engine.adapter.langchain4j.tools;

import de.augmentia.oc.engine.core.contract.tool.ToolSearch;
import de.augmentia.oc.engine.core.contract.tool.ToolSearchQuery;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.ToolName;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.service.tool.search.ToolSearchRequest;
import dev.langchain4j.service.tool.search.ToolSearchResult;
import dev.langchain4j.service.tool.search.ToolSearchStrategy;
import dev.langchain4j.service.tool.search.simple.SimpleToolSearchStrategy;
import dev.langchain4j.service.tool.search.vector.VectorToolSearchStrategy;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * QOC {@link ToolSearch} over a LangChain4j {@link ToolSearchStrategy}.
 *
 * <p>The strategy only ranks; it never executes tools and never sees QOC's
 * permission rules. The caller re-applies the rules to every discovered name,
 * so a search can only widen the snapshot within what the rules allow.</p>
 */
public final class LangChain4jToolSearch implements ToolSearch {

    static final String SEARCH_TOOL_NAME = "tool_search_tool";
    static final String ARGUMENT_NAME = "terms";

    private final ToolSearchStrategy strategy;

    public LangChain4jToolSearch(ToolSearchStrategy strategy) {
        if (strategy == null) throw new IllegalArgumentException("strategy must not be null");
        this.strategy = strategy;
    }

    /** Case-insensitive term matching over tool name and description. */
    public static LangChain4jToolSearch simple(int maxResults) {
        return new LangChain4jToolSearch(SimpleToolSearchStrategy.builder()
                .toolName(SEARCH_TOOL_NAME)
                .toolArgumentName(ARGUMENT_NAME)
                .maxResults(maxResults)
                .build());
    }

    /** Embedding-based similarity search; needs a configured {@link EmbeddingModel}. */
    public static LangChain4jToolSearch vector(EmbeddingModel embeddingModel, int maxResults) {
        if (embeddingModel == null) throw new IllegalArgumentException("embeddingModel must not be null");
        return new LangChain4jToolSearch(VectorToolSearchStrategy.builder()
                .embeddingModel(embeddingModel)
                .toolName(SEARCH_TOOL_NAME)
                .toolArgumentName(ARGUMENT_NAME)
                .maxResults(maxResults)
                .build());
    }

    @Override
    public Set<ToolName> discover(ToolSearchQuery query, ToolSnapshot snapshot) {
        if (query == null || snapshot == null || snapshot.definitions().isEmpty()) return Set.of();
        List<ToolSpecification> searchable = snapshot.list().stream()
                .map(definition -> ToolSpecifications.toToolSpecification(definition, false))
                .toList();
        List<JsonValue> terms = terms(query.text());
        if (terms.isEmpty()) return Set.of();
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .id("tool-search")
                .name(SEARCH_TOOL_NAME)
                .arguments(Json.encode(JsonValue.of(Map.of(ARGUMENT_NAME, JsonValue.of(terms)))))
                .build();
        ToolSearchResult result = strategy.search(ToolSearchRequest.builder()
                .toolExecutionRequest(request)
                .searchableTools(searchable)
                .invocationContext(invocationContext(query))
                .build());
        Set<ToolName> names = new LinkedHashSet<>();
        for (String name : result.foundToolNames()) {
            if (names.size() >= query.maxResults()) break;
            if (snapshot.definitions().containsKey(new ToolName(name))) {
                names.add(new ToolName(name));
            }
        }
        return names;
    }

    /**
     * Minimal invocation context required by the LC search request. QOC has no
     * LC invocation; the fields identify the port call for listeners.
     */
    private static dev.langchain4j.invocation.InvocationContext invocationContext(ToolSearchQuery query) {
        return dev.langchain4j.invocation.InvocationContext.builder()
                .invocationId(java.util.UUID.randomUUID())
                .interfaceName("de.augmentia.oc.engine.core.contract.tool.ToolSearch")
                .methodName("discover")
                .methodArguments(List.of(query.text()))
                .chatMemoryId("qoc")
                .invocationParameters(dev.langchain4j.invocation.InvocationParameters.from(Map.of()))
                .timestamp(java.time.Instant.now())
                .build();
    }

    private static List<JsonValue> terms(String text) {
        if (text == null || text.isBlank()) return List.of();
        return java.util.Arrays.stream(text.toLowerCase(java.util.Locale.ROOT)
                        .split("[^\\p{L}\\p{N}_-]+"))
                .filter(term -> !term.isBlank())
                .distinct()
                .map(JsonValue::of)
                .toList();
    }
}
