package de.augmentia.oc.engine.core.port.store;

import javax.sql.DataSource;

/**
 * SPI for provenance-store backends.
 *
 * <p>The core engine discovers an optional factory through
 * {@link java.util.ServiceLoader}. Without one (for example in the
 * {@code native-core} profile) provenance creation returns {@code null} and
 * the extension ports fall back to {@link de.augmentia.oc.engine.core.noop.NoOpProvenanceStore}.</p>
 */
public interface ProvenanceStoreFactory {

    /** Whether this factory should be used in the current build. */
    default boolean enabled() { return true; }

    /**
     * Creates a provenance store for the configured backend.
     *
     * @param backend    configured backend ({@code auto}, {@code memory}, {@code sql}, ...)
     * @param memoryMode whether the engine runs with the in-memory storage config
     * @param dataSource JDBC data source, or {@code null} when unavailable
     */
    ProvenanceStore create(String backend, boolean memoryMode, DataSource dataSource);
}
