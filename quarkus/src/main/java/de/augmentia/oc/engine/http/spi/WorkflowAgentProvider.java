package de.augmentia.oc.engine.http.spi;

import java.util.List;

/**
 * Optional bridge from the workflow agent store into core chat/session code.
 * Engine-only builds have no implementation; full builds provide one.
 */
public interface WorkflowAgentProvider {

    /** Resolves an id or exact name, or {@code null} when absent. */
    WorkflowAgentView find(String idOrName);

    /** Lists all workflow-managed agents. */
    List<WorkflowAgentView> list();
}
