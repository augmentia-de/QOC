package de.augmentia.qoc.workflowrunner.registry;

import de.augmentia.qoc.workflowrunner.config.FactoryData;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Loads a {@link NodeRegistry} through the factory fallback chain.
 *
 * <p>Resolution order: an explicitly configured path
 * ({@code engine.registry.node.path}), then
 * {@code <engine.factory.data-dir>/registries/node_registry.yaml}, then the
 * classpath resource {@code /registry/node_registry.yaml}. When none of them
 * exists an <em>empty</em> registry is returned — callers must treat that as
 * "no registry configured" and keep their built-in node types.</p>
 */
public final class NodeRegistryLoader {

    static final String FILE_NAME = "node_registry.yaml";
    static final String KIND = "registries";
    static final String CLASSPATH = "/registry/node_registry.yaml";

    private NodeRegistryLoader() {}

    /** Loads the registry from the config directory, falling back to classpath. */
    public static NodeRegistry load() {
        return load(FactoryData.fromConfig());
    }

    /** Loads the registry for a given external directory. */
    public static NodeRegistry load(FactoryData data) {
        Optional<InputStream> in = data.open(KIND, FILE_NAME, CLASSPATH);
        if (in.isEmpty()) return NodeRegistry.empty();
        try (InputStream stream = in.get()) {
            return NodeRegistry.load(stream);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read node registry: " + e.getMessage(), e);
        }
    }
}
