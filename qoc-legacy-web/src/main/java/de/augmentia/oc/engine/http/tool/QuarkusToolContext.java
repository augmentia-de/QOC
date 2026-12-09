package de.augmentia.oc.engine.http.tool;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.port.world.FileSystem;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.runtime.QocEngine;

import java.nio.file.Path;

public record QuarkusToolContext(
        Engine engine,
        PermissionGate permissionGate,
        Path workspacePath,
        de.augmentia.oc.engine.core.port.world.ProcessRunner processRunner,
        FileSystem fileSystem
) {
    public QocEngine qocEngine() {
        return engine.qocEngine();
    }
}
