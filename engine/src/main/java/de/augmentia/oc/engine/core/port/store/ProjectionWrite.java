package de.augmentia.oc.engine.core.port.store;

/**
 * A projection write that is executed inside the journal's transaction.
 */
@FunctionalInterface
public interface ProjectionWrite {

    void write(ProjectionTransaction transaction);
}
