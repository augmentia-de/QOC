package de.augmentia.oc.engine.core.wiring;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;

import java.nio.file.Path;

/**
 * Immutable inputs available to a {@link ToolContributor}.
 */
public record ToolContributorContext(
        Stores stores,
        ToolDependencies dependencies,
        ExtensionPorts extensions,
        Path workspace,
        PermissionGate permissionGate
) {
    public ToolContributorContext {
        if (stores == null) {
            throw new IllegalArgumentException("stores must not be null");
        }
        if (dependencies == null) {
            dependencies = ToolDependencies.none();
        }
        if (extensions == null) {
            extensions = ExtensionPorts.defaults();
        }
        if (workspace == null) {
            workspace = Path.of(".").toAbsolutePath().normalize();
        }
        if (permissionGate == null) {
            permissionGate = request -> { };
        }
    }
}
