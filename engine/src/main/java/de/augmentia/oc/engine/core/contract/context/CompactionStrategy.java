package de.augmentia.oc.engine.core.contract.context;

/**
 * Strategy for compacting conversation/workflow context. Analogous to
 * {@link de.augmentia.oc.engine.core.wiring.ToolContributor}: implementations
 * are discovered via {@link java.util.ServiceLoader}.
 */
public interface CompactionStrategy {

    /** Unique strategy name (e.g. "truncate", "filter_keys", "bulletize"). */
    String name();

    /** Whether this strategy is enabled. */
    default boolean enabled() { return true; }

    /**
     * Compacts the given raw context text into a smaller representation.
     *
     * @param raw  the raw context text
     * @param opts options (maxChars, keepHead, keepTail, keys, include, exclude)
     * @return the compacted text
     */
    String compact(String raw, java.util.Map<String, Object> opts);
}