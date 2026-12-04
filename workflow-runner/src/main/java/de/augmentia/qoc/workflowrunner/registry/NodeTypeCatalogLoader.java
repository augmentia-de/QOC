package de.augmentia.qoc.workflowrunner.registry;

import de.augmentia.qoc.workflowrunner.config.FactoryData;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Builds a {@link NodeTypeCatalog} from the factory-data sources.
 *
 * <p>Resolution order:</p>
 * <ol>
 *   <li>{@code <factory-data>/registries/node_registry.yaml} (or the
 *       classpath fallback {@code /registry/node_registry.yaml}),</li>
 *   <li>every {@code <factory-data>/registries/node_types/*.yaml} fragment in
 *       filename order (additive),</li>
 *   <li>the explicit override file from {@code engine.registry.node.path}
 *       (replaces duplicate IDs and aliases).</li>
 * </ol>
 *
 * <p>No JARs are scanned. This is the "Weg A" loader: node types are data,
 * handlers are existing Java handlers.</p>
 */
public final class NodeTypeCatalogLoader {

    public static final String EXPLICIT_PATH_PROPERTY = "engine.registry.node.path";
    public static final String EXPLICIT_PATH_ENV = "ENGINE_REGISTRY_NODE_PATH";
    static final String NODE_TYPES_DIR = "node_types";

    private NodeTypeCatalogLoader() {}

    public static NodeTypeCatalog load() {
        return load(FactoryData.fromConfig());
    }

    public static NodeTypeCatalog load(FactoryData data) {
        String configured = FactoryData.read(EXPLICIT_PATH_PROPERTY, EXPLICIT_PATH_ENV);
        Path explicit = configured == null || configured.isBlank()
                ? null : Path.of(configured.trim());
        return load(data, explicit);
    }

    public static NodeTypeCatalog load(FactoryData data, Path explicitOverride) {
        FactoryData source = data == null ? FactoryData.fromConfig() : data;
        NodeRegistry registry = NodeRegistry.empty();

        // 1. Base registry. A missing external file falls back to the classpath;
        //    a corrupt file surfaces instead of silently degrading.
        Optional<InputStream> base = source.open(NodeRegistryLoader.KIND,
                NodeRegistryLoader.FILE_NAME, NodeRegistryLoader.CLASSPATH);
        if (base.isPresent()) {
            registry = registry.mergedWith(read(base.get(), "base registry"), false);
        }

        // 2. Optional directory of individual descriptors.
        Path nodeTypesDir = source.dataDir() == null ? null
                : source.dataDir().resolve(NodeRegistryLoader.KIND).resolve(NODE_TYPES_DIR);
        if (nodeTypesDir != null && Files.isDirectory(nodeTypesDir)) {
            List<Path> files = listYaml(nodeTypesDir);
            for (Path file : files) {
                registry = registry.mergedWith(read(file), false);
            }
        }

        // 3. Explicit override wins over every source above.
        if (explicitOverride != null && Files.isRegularFile(explicitOverride)) {
            registry = registry.mergedWith(read(explicitOverride), true);
        }

        registry.validate();
        return new NodeTypeCatalog(registry);
    }

    private static NodeRegistry read(InputStream in, String label) {
        try (InputStream stream = in) {
            return NodeRegistry.load(stream);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Cannot read node registry " + label + ": "
                    + e.getMessage(), e);
        }
    }

    private static NodeRegistry read(Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            return NodeRegistry.load(in);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Cannot read node registry " + path + ": "
                    + e.getMessage(), e);
        }
    }

    private static List<Path> listYaml(Path dir) {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".yaml") || name.endsWith(".yml");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(files::add);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot list node type directory " + dir, e);
        }
        return files;
    }
}
