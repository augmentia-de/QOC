package de.augmentia.oc.engine.adapter.langchain4j.rag;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.RetrievedChunk;
import de.augmentia.oc.engine.core.port.world.DocumentRetrieval;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeSearchToolTest {

    private static RetrievedChunk chunk(String source, String text) {
        return new RetrievedChunk("id-" + source, text, source, 0.9, Map.of());
    }

    @Test
    void returnsBoundedChunkText() {
        DocumentRetrieval retrieval = (query, topK) -> List.of(chunk("a.md", "alpha content"));
        ToolDefinition definition = KnowledgeSearchTool.definition(retrieval);

        ToolOutcome outcome = definition.execute().execute(
                JsonValue.of(Map.of("query", JsonValue.of("alpha"))), null);

        assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
        ToolOutcome.Ok ok = (ToolOutcome.Ok) outcome;
        assertThat(ok.result().content().getFirst().toString()).contains("a.md").contains("alpha content");
    }

    @Test
    void clampsTopKAndPassesTheDefault() {
        List<Integer> requested = new ArrayList<>();
        DocumentRetrieval retrieval = (query, topK) -> {
            requested.add(topK);
            return List.of();
        };
        ToolDefinition definition = KnowledgeSearchTool.definition(retrieval);

        definition.execute().execute(JsonValue.of(Map.of("query", JsonValue.of("x"))), null);
        definition.execute().execute(JsonValue.of(Map.of(
                "query", JsonValue.of("x"), "top_k", JsonValue.of(999L))), null);

        assertThat(requested).containsExactly(KnowledgeSearchTool.DEFAULT_TOP_K,
                KnowledgeSearchTool.MAX_TOP_K);
    }

    @Test
    void emptyAndInvalidAndUnavailableOutcomes() {
        ToolDefinition empty = KnowledgeSearchTool.definition((query, topK) -> List.of());
        assertThat(empty.execute().execute(JsonValue.of(Map.of("query", JsonValue.of("x"))), null))
                .isInstanceOf(ToolOutcome.Empty.class);

        ToolDefinition invalid = KnowledgeSearchTool.definition((query, topK) -> List.of());
        assertThat(invalid.execute().execute(JsonValue.of("no-object"), null))
                .isInstanceOf(ToolOutcome.InvalidArgument.class);
        assertThat(invalid.execute().execute(JsonValue.of(Map.of()), null))
                .isInstanceOf(ToolOutcome.InvalidArgument.class);

        DocumentRetrieval broken = (query, topK) -> {
            throw new IllegalStateException("store offline");
        };
        ToolDefinition unavailable = KnowledgeSearchTool.definition(broken);
        ToolOutcome outcome = unavailable.execute().execute(
                JsonValue.of(Map.of("query", JsonValue.of("x"))), null);
        assertThat(outcome).isInstanceOf(ToolOutcome.Unavailable.class);
        assertThat(((ToolOutcome.Unavailable) outcome).message()).contains("store offline");
    }

    @Test
    void renderingIsTruncated() {
        List<RetrievedChunk> chunks = List.of(chunk("big.md",
                "x".repeat(KnowledgeSearchTool.MAX_OUTPUT_CHARS + 100)));

        String rendered = KnowledgeSearchTool.render(chunks);

        assertThat(rendered).endsWith("…[truncated]");
        assertThat(rendered.length()).isLessThan(KnowledgeSearchTool.MAX_OUTPUT_CHARS + 50);
    }
}
