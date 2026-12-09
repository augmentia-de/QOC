package de.augmentia.oc.engine.core.model;

import java.util.Map;

/**
 * One retrieved knowledge chunk. {@code score} is the retriever's similarity
 * score (higher is better); {@code source} identifies the ingested document.
 */
public record RetrievedChunk(String id, String text, String source, double score,
                             Map<String, String> metadata) {

    public RetrievedChunk {
        if (id == null) id = "";
        if (text == null) text = "";
        if (source == null) source = "";
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
}
