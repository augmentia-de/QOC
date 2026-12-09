package de.augmentia.oc.engine.adapter.langchain4j.rag;

import de.augmentia.oc.engine.core.model.KnowledgeSource;
import de.augmentia.oc.engine.core.model.RetrievedChunk;
import de.augmentia.oc.engine.core.port.world.DocumentIngestion;
import de.augmentia.oc.engine.core.port.world.DocumentRetrieval;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * QOC knowledge ports backed by LangChain4j building blocks: a document loader,
 * a recursive splitter, an {@link EmbeddingModel} and an {@link EmbeddingStore}.
 *
 * <p>Ingestion and retrieval share the store, so the adapter is one object for
 * both ports. The store is a constructor dependency: tests use
 * {@code InMemoryEmbeddingStore}, deployments a persistent store.</p>
 */
public final class LangChain4jRag implements DocumentIngestion, DocumentRetrieval {

    public static final String SOURCE_METADATA = "source";
    private static final int DEFAULT_MAX_SEGMENT_SIZE = 800;
    private static final int DEFAULT_OVERLAP = 100;

    private final EmbeddingModel embeddingModel;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final int defaultMaxSegmentSize;
    private final int defaultOverlap;

    public LangChain4jRag(EmbeddingModel embeddingModel, EmbeddingStore<TextSegment> embeddingStore) {
        this(embeddingModel, embeddingStore, DEFAULT_MAX_SEGMENT_SIZE, DEFAULT_OVERLAP);
    }

    public LangChain4jRag(EmbeddingModel embeddingModel, EmbeddingStore<TextSegment> embeddingStore,
                          int defaultMaxSegmentSize, int defaultOverlap) {
        if (embeddingModel == null || embeddingStore == null) {
            throw new IllegalArgumentException("embeddingModel and embeddingStore must not be null");
        }
        this.embeddingModel = embeddingModel;
        this.embeddingStore = embeddingStore;
        this.defaultMaxSegmentSize = defaultMaxSegmentSize <= 0 ? DEFAULT_MAX_SEGMENT_SIZE : defaultMaxSegmentSize;
        this.defaultOverlap = Math.max(0, defaultOverlap);
    }

    @Override
    public String ingest(KnowledgeSource source, Map<String, String> options) {
        if (source == null) throw new IllegalArgumentException("source must not be null");
        Map<String, String> opts = options == null ? Map.of() : options;
        int maxSegmentSize = intOption(opts, "max-segment-size", defaultMaxSegmentSize);
        int overlap = Math.min(intOption(opts, "overlap", defaultOverlap), Math.max(0, maxSegmentSize - 1));

        List<TextSegment> segments = new ArrayList<>();
        for (Document document : load(source)) {
            segments.addAll(DocumentSplitters.recursive(maxSegmentSize, overlap).split(document));
        }
        if (segments.isEmpty()) return "";
        List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
        List<String> ids = embeddingStore.addAll(embeddings, segments);
        return ids.isEmpty() ? "" : ids.getFirst();
    }

    @Override
    public List<RetrievedChunk> retrieve(String query, int topK) {
        if (query == null || query.isBlank() || topK <= 0) return List.of();
        Embedding queryEmbedding = embeddingModel.embed(query).content();
        EmbeddingSearchResult<TextSegment> result = embeddingStore.search(EmbeddingSearchRequest.builder()
                .queryEmbedding(queryEmbedding)
                .maxResults(topK)
                .build());
        return result.matches().stream().map(LangChain4jRag::toChunk).toList();
    }

    private List<Document> load(KnowledgeSource source) {
        String uri = source.uri();
        Path path;
        try {
            path = uri.startsWith("file:") ? Path.of(java.net.URI.create(uri)) : Path.of(uri);
        } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e) {
            throw new IllegalArgumentException("unsupported knowledge source: " + uri
                    + " (only local file paths are supported)", e);
        }
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("knowledge source does not exist: " + uri);
        }
        Metadata metadata = Metadata.from(Map.of(SOURCE_METADATA, path.toAbsolutePath().normalize().toString()));
        if (Files.isDirectory(path)) {
            List<Document> documents = FileSystemDocumentLoader.loadDocumentsRecursively(path);
            return documents.stream()
                    .map(document -> Document.from(document.text(), merge(document.metadata(), metadata)))
                    .toList();
        }
        Document document = FileSystemDocumentLoader.loadDocument(path);
        return List.of(Document.from(document.text(), merge(document.metadata(), metadata)));
    }

    private static Metadata merge(Metadata original, Metadata extra) {
        Map<String, Object> merged = new java.util.LinkedHashMap<>(original.toMap());
        merged.putAll(extra.toMap());
        return Metadata.from(merged);
    }

    private static RetrievedChunk toChunk(EmbeddingMatch<TextSegment> match) {
        TextSegment segment = match.embedded();
        String source = segment == null ? "" : segment.metadata().getString(SOURCE_METADATA);
        return new RetrievedChunk(match.embeddingId(), segment == null ? "" : segment.text(),
                source == null ? "" : source, match.score(), stringMetadata(segment == null ? null : segment.metadata()));
    }

    private static Map<String, String> stringMetadata(Metadata metadata) {
        if (metadata == null) return Map.of();
        Map<String, String> values = new java.util.LinkedHashMap<>();
        metadata.toMap().forEach((key, value) -> values.put(key, value == null ? "" : value.toString()));
        return Map.copyOf(values);
    }

    private static int intOption(Map<String, String> options, String key, int fallback) {
        String raw = options.get(key);
        if (raw == null || raw.isBlank()) return fallback;
        try {
            int value = Integer.parseInt(raw.trim());
            return value > 0 ? value : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
