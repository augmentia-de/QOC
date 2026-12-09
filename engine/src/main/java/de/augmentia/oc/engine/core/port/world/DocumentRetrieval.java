package de.augmentia.oc.engine.core.port.world;

import de.augmentia.oc.engine.core.model.RetrievedChunk;

import java.util.List;

/**
 * Optional retrieval port for a knowledge base. Returns the most relevant
 * chunks for a query, best match first.
 */
public interface DocumentRetrieval {

    List<RetrievedChunk> retrieve(String query, int topK);
}
