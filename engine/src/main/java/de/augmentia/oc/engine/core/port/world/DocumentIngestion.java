package de.augmentia.oc.engine.core.port.world;

import de.augmentia.oc.engine.core.model.KnowledgeSource;

import java.util.Map;

/**
 * Optional ingestion port for a knowledge base. Implementations load, split
 * and embed a source; the returned id identifies the ingested document (or an
 * empty string when the source produced no chunks).
 */
public interface DocumentIngestion {

    String ingest(KnowledgeSource source, Map<String, String> options);
}
