package de.augmentia.oc.engine.adapter.langchain4j.rag;

import de.augmentia.oc.engine.core.model.KnowledgeSource;
import de.augmentia.oc.engine.core.model.RetrievedChunk;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangChain4jRagTest {

    @TempDir
    Path workspace;

    @Test
    void ingestionThenRetrievalRoundtrip() throws Exception {
        Path file = workspace.resolve("knowledge.txt");
        Files.writeString(file, "Alpha is the first letter.\n\nBeta comes after alpha.");
        LangChain4jRag rag = new LangChain4jRag(new BagOfLettersEmbeddingModel(),
                new InMemoryEmbeddingStore<>());

        String id = rag.ingest(KnowledgeSource.of(file.toString()), Map.of("max-segment-size", "60"));

        assertThat(id).isNotEmpty();
        List<RetrievedChunk> chunks = rag.retrieve("alpha", 2);
        assertThat(chunks).isNotEmpty();
        assertThat(chunks.getFirst().source()).isEqualTo(file.toAbsolutePath().normalize().toString());
        assertThat(chunks.getFirst().text().toLowerCase()).contains("alpha");
        assertThat(chunks.getFirst().metadata()).containsKey(LangChain4jRag.SOURCE_METADATA);
    }

    @Test
    void ingestsDirectoriesRecursively() throws Exception {
        Files.writeString(workspace.resolve("a.txt"), "gamma document");
        Path sub = Files.createDirectory(workspace.resolve("sub"));
        Files.writeString(sub.resolve("b.txt"), "delta document");
        LangChain4jRag rag = new LangChain4jRag(new BagOfLettersEmbeddingModel(),
                new InMemoryEmbeddingStore<>());

        rag.ingest(KnowledgeSource.of(workspace.toString()), Map.of());

        assertThat(rag.retrieve("gamma", 5)).isNotEmpty();
        assertThat(rag.retrieve("delta", 5)).isNotEmpty();
    }

    @Test
    void missingSourceIsRejected() {
        LangChain4jRag rag = new LangChain4jRag(new BagOfLettersEmbeddingModel(),
                new InMemoryEmbeddingStore<>());

        assertThatThrownBy(() -> rag.ingest(KnowledgeSource.of(workspace.resolve("missing.txt").toString()), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not exist");
    }

    @Test
    void blankQueryOrInvalidTopKReturnsNothing() {
        LangChain4jRag rag = new LangChain4jRag(new BagOfLettersEmbeddingModel(),
                new InMemoryEmbeddingStore<>());

        assertThat(rag.retrieve(" ", 5)).isEmpty();
        assertThat(rag.retrieve("alpha", 0)).isEmpty();
    }

    /** Deterministic 26-dimensional letter-count embedding. */
    private static final class BagOfLettersEmbeddingModel implements EmbeddingModel {

        @Override
        public Response<Embedding> embed(String text) {
            return Response.from(Embedding.from(vector(text)));
        }

        @Override
        public Response<Embedding> embed(TextSegment textSegment) {
            return embed(textSegment.text());
        }

        @Override
        public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
            return Response.from(segments.stream().map(segment -> Embedding.from(vector(segment.text()))).toList());
        }

        @Override
        public int dimension() {
            return 26;
        }

        private static float[] vector(String text) {
            float[] values = new float[26];
            String lower = text == null ? "" : text.toLowerCase(java.util.Locale.ROOT);
            for (char c : lower.toCharArray()) {
                if (c >= 'a' && c <= 'z') values[c - 'a'] += 1;
            }
            double norm = 0;
            for (float value : values) norm += value * value;
            norm = Math.sqrt(norm);
            if (norm > 0) {
                for (int i = 0; i < values.length; i++) values[i] /= (float) norm;
            }
            return values;
        }
    }
}
