package de.augmentia.oc.engine.adapter.langchain4j.memory;

import de.augmentia.oc.engine.runtime.memory.MemoryEmbedding;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jMemoryEmbeddingTest {

    private static final class FixedEmbeddingModel implements EmbeddingModel {
        private final float[] vector;

        private FixedEmbeddingModel(float[] vector) {
            this.vector = vector;
        }

        @Override
        public Response<Embedding> embed(String text) {
            return Response.from(Embedding.from(vector));
        }

        @Override
        public Response<Embedding> embed(TextSegment textSegment) {
            return embed(textSegment.text());
        }

        @Override
        public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
            return Response.from(segments.stream().map(s -> Embedding.from(vector)).toList());
        }
    }

    @Test
    void mapsLcVectorToDoubleArray() {
        LangChain4jMemoryEmbedding provider =
                new LangChain4jMemoryEmbedding(new FixedEmbeddingModel(new float[]{0.25f, -0.5f}));

        assertThat(provider.embed("text")).containsExactly(0.25, -0.5);
    }

    @Test
    void emptyVectorFallsBackToHashing() {
        LangChain4jMemoryEmbedding provider =
                new LangChain4jMemoryEmbedding(new FixedEmbeddingModel(new float[0]));

        assertThat(provider.embed("text")).isEqualTo(MemoryEmbedding.vector("text"));
    }

    @Test
    void missingModelOrErrorFallsBackToHashing() {
        assertThat(new LangChain4jMemoryEmbedding(null).embed("text"))
                .isEqualTo(MemoryEmbedding.vector("text"));

        EmbeddingModel broken = new EmbeddingModel() {
            @Override
            public Response<Embedding> embed(String text) {
                throw new IllegalStateException("embedding offline");
            }
        };
        assertThat(new LangChain4jMemoryEmbedding(broken).embed("text"))
                .isEqualTo(MemoryEmbedding.vector("text"));
    }
}
