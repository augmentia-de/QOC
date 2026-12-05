package de.augmentia.oc.engine.runtime.workflow;

/**
 * Marker type for the opaque context owned by a workflow runner.
 *
 * <p>The engine only passes this object back to the {@link WorkflowStepProvider};
 * it never inspects it. The marker replaces the former {@code Object}
 * parameter so hosts cannot accidentally pass an unrelated value.</p>
 */
public interface WorkflowStepContext {
}
