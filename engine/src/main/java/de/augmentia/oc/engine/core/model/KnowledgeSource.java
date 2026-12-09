package de.augmentia.oc.engine.core.model;

/**
 * One knowledge source for ingestion: a URI (file path, {@code file:} or
 * provider-specific scheme) plus an optional media type hint.
 */
public record KnowledgeSource(String uri, Option<String> mediaType) {

    public KnowledgeSource {
        if (uri == null || uri.isBlank()) throw new IllegalArgumentException("uri must not be blank");
        if (mediaType == null) mediaType = Option.none();
    }

    public static KnowledgeSource of(String uri) {
        return new KnowledgeSource(uri, Option.none());
    }

    public static KnowledgeSource of(String uri, String mediaType) {
        return new KnowledgeSource(uri, Option.of(mediaType));
    }
}
