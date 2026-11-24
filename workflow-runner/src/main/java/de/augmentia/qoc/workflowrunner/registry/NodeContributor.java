package de.augmentia.qoc.workflowrunner.registry;

import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

/**
 * Optional contributor of workflow node handlers.
 *
 * <p>Contributors are discovered through {@link java.util.ServiceLoader} when a
 * {@link de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher} is
 * created. The built-in node types are contributed by
 * {@link de.augmentia.qoc.workflowrunner.runner.BuiltInNodeContributor}, which
 * always runs first. A later contributor may override a built-in type.</p>
 *
 * <p>The supplied {@link NodeRegistry} is the registry installed by the host
 * (canonical IDs plus aliases). It lets a contributor register handlers for the
 * canonical ID and its aliases, for example:</p>
 *
 * <pre>{@code
 * String canonical = registry.resolve("gate_test_integrity");
 * dispatcher.registerHandler(canonical, handler);
 * registry.aliases().forEach((alias, target) -> {
 *     if (canonical.equals(target)) dispatcher.registerHandler(alias, handler);
 * });
 * }</pre>
 *
 * <p>A new node type must also be declared in {@code node_registry.yaml} (or
 * another registry source) so that {@code GraphCompiler} accepts workflows
 * that use it. Registering a handler alone does not make the type valid at
 * graph-validation time.</p>
 *
 * <p>A contributor must not throw for an optional artefact. The dispatcher
 * isolates failures so one broken addon cannot prevent the workflow engine
 * from starting.</p>
 *
 * <p>For UI display, each contributor exposes its identity and the set of
 * node IDs it contributes. The UI can group nodes by contributor and render
 * collapsible sections. Optional/lazy loading is supported via {@link #enabled()}.</p>
 */
public interface NodeContributor {

    /**
     * Unique identifier for this contributor (e.g. "built-in", "factory-gate",
     * "factory-governance"). Used by the UI to group nodes into collapsible
     * sections.
     */
    default String contributorId() {
        return getClass().getSimpleName();
    }

    /**
     * Human-readable display name for the contributor (e.g. "Built-in Nodes",
     * "Factory Gate Nodes"). Shown as the section header in the UI.
     */
    default String contributorDisplayName() {
        return contributorId();
    }

    /**
     * The set of canonical node IDs this contributor provides.
     * Used by the UI to group nodes into collapsible sections per contributor.
     * Returns an empty set if the contributor does not declare its nodes
     * (backward-compatible default).
     */
    default Set<String> contributedNodeIds() {
        return Set.of();
    }

    /**
     * Registers zero or more node handlers.
     *
     * @param registry   the node registry in effect; never {@code null}, but may
     *                   be empty when no registry artefact is configured
     * @param dispatcher the dispatcher that receives the handlers
     */
    void register(NodeRegistry registry, NodeDispatcher dispatcher);

    /**
     * Whether this contributor should run.
     *
     * <p>Defaults to {@code true}. A disabled contributor is skipped without
     * being asked to register anything. Set to {@code false} for optional
     * lazy loading (e.g. when the contributor's artefacts are not present).</p>
     */
    default boolean enabled() {
        return true;
    }
}
