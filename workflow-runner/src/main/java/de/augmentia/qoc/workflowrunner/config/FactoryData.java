package de.augmentia.qoc.workflowrunner.config;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Resolves factory artefacts (registries, policies, schemas) through the
 * fallback chain defined in {@code docs/factory/external-directory-spec.md} §5:
 *
 * <ol>
 *   <li>explicitly configured path (system property or environment variable),</li>
 *   <li>the external directory ({@code engine.factory.data-dir}, default
 *       {@code ./factory-data}),</li>
 *   <li>the classpath resource,</li>
 *   <li>no artefact at all — the caller falls back to built-in defaults.</li>
 * </ol>
 *
 * <p>No artefact is mandatory. A missing file never breaks the default
 * behaviour; it only means that the next stage of the chain is used. This class
 * therefore never throws for a missing file, only for unreadable content.</p>
 *
 * <p>The configuration is read from system properties first and from the
 * environment second, mirroring {@code GenerateConfig}. Both spellings are
 * accepted ({@code engine.factory.data-dir} and
 * {@code ENGINE_FACTORY_DATA_DIR}) because the Quarkus layer maps one onto the
 * other.</p>
 */
public final class FactoryData {

    /** Property/env key for the root of the external directory. */
    public static final String DATA_DIR_KEY = "engine.factory.data-dir";
    /** Environment variable counterpart of {@link #DATA_DIR_KEY}. */
    public static final String DATA_DIR_ENV = "ENGINE_FACTORY_DATA_DIR";

    private static final String DEFAULT_DATA_DIR = "./factory-data";

    private final Path dataDir;

    private FactoryData(Path dataDir) {
        this.dataDir = dataDir;
    }

    /**
     * Resolves the external directory from configuration.
     *
     * @return a resolver rooted at the configured (or default) directory
     */
    public static FactoryData fromConfig() {
        String configured = read(DATA_DIR_KEY, DATA_DIR_ENV);
        Path root = (configured == null || configured.isBlank())
                ? Path.of(DEFAULT_DATA_DIR)
                : Path.of(configured.trim());
        return new FactoryData(root);
    }

    /** Resolver rooted at an explicit directory (tests, embedded hosts). */
    public static FactoryData of(Path dataDir) {
        return new FactoryData(dataDir);
    }

    /** The configured root directory; may not exist. */
    public Path dataDir() {
        return dataDir;
    }

    /**
     * Opens an artefact from {@code <dataDir>/<kind>/<fileName>} or, if that is
     * missing, from the given classpath resource.
     *
     * @param kind             subdirectory inside the external directory
     *                         ({@code policies}, {@code registries}, {@code schemas})
     * @param fileName         artefact file name, e.g. {@code execution_policy.yaml}
     * @param classpathResource fallback resource, e.g.
     *                         {@code /policy/execution_policy.yaml}; may be {@code null}
     * @return the first existing source, never {@code null}
     */
    public Optional<InputStream> open(String kind, String fileName, String classpathResource) {
        return open(kind, fileName, classpathResource, List.of());
    }

    /**
     * Opens an artefact, additionally honouring explicitly configured paths
     * before the external directory and the classpath.
     *
     * @param kind              subdirectory inside the external directory
     * @param fileName          artefact file name
     * @param classpathResource classpath fallback (may be {@code null})
     * @param explicitPaths     absolute or relative paths that win over the
     *                          external directory, in declaration order
     * @return the first existing source, never {@code null}
     */
    public Optional<InputStream> open(String kind, String fileName, String classpathResource,
                                      List<Path> explicitPaths) {
        if (explicitPaths != null) {
            for (Path explicit : explicitPaths) {
                InputStream in = openFile(explicit);
                if (in != null) return Optional.of(in);
            }
        }
        if (dataDir != null && kind != null && fileName != null) {
            InputStream in = openFile(dataDir.resolve(kind).resolve(fileName));
            if (in != null) return Optional.of(in);
        }
        return openClasspath(classpathResource);
    }

    /** Opens a classpath resource, tolerating a missing leading slash. */
    public static Optional<InputStream> openClasspath(String resource) {
        if (resource == null || resource.isBlank()) return Optional.empty();
        String name = resource.startsWith("/") ? resource : "/" + resource;
        InputStream in = FactoryData.class.getResourceAsStream(name);
        return in == null ? Optional.empty() : Optional.of(in);
    }

    /**
     * Reads a configuration value without failing on a blank entry.
     *
     * @param property     system property name (dotted form)
     * @param environment  environment variable name (upper snake case form)
     * @return the value, or {@code null} when neither source is set
     */
    public static String read(String property, String environment) {
        String value = property == null ? null : System.getProperty(property);
        if (value == null && environment != null) {
            value = System.getenv().getOrDefault(environment, null);
        }
        return value;
    }

    private static InputStream openFile(Path path) {
        if (path == null || !Files.isReadable(path) || Files.isDirectory(path)) return null;
        try {
            return Files.newInputStream(path);
        } catch (java.io.IOException unreadable) {
            return null;
        }
    }
}
