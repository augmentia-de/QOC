package de.augmentia.oc.engine.core.contract.tool;

/**
 * Input for an optional tool search. {@code text} is the user/agent query;
 * {@code maxResults} bounds the number of discovered tools.
 */
public record ToolSearchQuery(String text, int maxResults) {

    public static final int DEFAULT_MAX_RESULTS = 5;

    public ToolSearchQuery {
        if (text == null) text = "";
        if (maxResults <= 0) maxResults = DEFAULT_MAX_RESULTS;
    }

    public static ToolSearchQuery of(String text) {
        return new ToolSearchQuery(text, DEFAULT_MAX_RESULTS);
    }

    public static ToolSearchQuery of(String text, int maxResults) {
        return new ToolSearchQuery(text, maxResults);
    }
}
