package de.augmentia.oc.engine.adapter.langchain4j.memory;

import de.augmentia.oc.engine.runtime.memory.MemoryEmbedding;
import de.augmentia.oc.engine.runtime.memory.MemoryEmbeddingProvider;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.embedding.EmbeddingModel;

/**
 * Memory embedding over a LangChain4j {@link EmbeddingModel}.
 *
 * <p>Fail-open like the HTTP variant: a missing model, an error or an empty
 * vector falls back to the deterministic feature-hashing embedding, so memory
 * retrieval never breaks because an embedding provider is down.</p>
 */
public final class LangChain4jMemoryEmbedding implements MemoryEmbeddingProvider {

    private final EmbeddingModel embeddingModel;

    public LangChain4jMemoryEmbedding(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    @Override
    public double[] embed(String text) {
        if (embeddingModel == null) return MemoryEmbedding.vector(text);
        try {
            Embedding embedding = embeddingModel.embed(text).content();
            if (embedding == null || embedding.vector() == null || embedding.vector().length == 0) {
                return MemoryEmbedding.vector(text);
            }
            float[] vector = embedding.vector();
            double[] result = new double[vector.length];
            for (int i = 0; i < vector.length; i++) result[i] = vector[i];
            return result;
        } catch (RuntimeException e) {
            return MemoryEmbedding.vector(text);
        }
    }
}
