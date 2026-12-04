package de.augmentia.oc.engine.http.spi;

/**
 * Optional workflow lifecycle hook. Full builds implement it with the
 * workflow recovery bean; engine-only builds leave it unresolved.
 */
public interface WorkflowLifecycle {

    void importAgents();
}
