package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.langchain4j.rag.LangChain4jRag;
import de.augmentia.oc.engine.core.port.world.DocumentIngestion;
import de.augmentia.oc.engine.core.port.world.DocumentRetrieval;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Opt-in RAG support: builds the LangChain4j knowledge adapter from the
 * configured {@link EmbeddingModel} and an {@link EmbeddingStore} bean.
 *
 * <p>{@code engine.rag.enabled=false} (default) keeps everything off. Without
 * an {@code EmbeddingStore} bean an in-memory store is used (non-durable,
 * intended for single-process use and tests). Enabling RAG without any
 * embedding model fails fast at startup.</p>
 */
@ApplicationScoped
public class RagSupport {

    @Inject
    Instance<EmbeddingModel> embeddingModel;

    @Inject
    Instance<EmbeddingStore<TextSegment>> embeddingStore;

    @ConfigProperty(name = "engine.rag.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "engine.rag.max-segment-size", defaultValue = "800")
    int maxSegmentSize;

    @ConfigProperty(name = "engine.rag.overlap", defaultValue = "100")
    int overlap;

    private volatile LangChain4jRag rag;

    public boolean enabled() {
        return enabled;
    }

    /** The shared knowledge adapter, or {@code null} when RAG is disabled. */
    public LangChain4jRag rag() {
        if (!enabled) return null;
        LangChain4jRag current = rag;
        if (current != null) return current;
        synchronized (this) {
            if (rag != null) return rag;
            if (embeddingModel == null || embeddingModel.isUnsatisfied()) {
                throw new IllegalStateException(
                        "engine.rag.enabled=true requires a LangChain4j EmbeddingModel bean");
            }
            EmbeddingStore<TextSegment> store = embeddingStore == null || embeddingStore.isUnsatisfied()
                    ? new InMemoryEmbeddingStore<>()
                    : embeddingStore.get();
            rag = new LangChain4jRag(embeddingModel.get(), store, maxSegmentSize, overlap);
            return rag;
        }
    }

    public DocumentRetrieval retrieval() {
        return rag();
    }

    public DocumentIngestion ingestion() {
        return rag();
    }
}
