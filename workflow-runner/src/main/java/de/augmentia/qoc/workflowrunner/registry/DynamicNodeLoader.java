package de.augmentia.qoc.workflowrunner.registry;

import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Loads workflow node contributors dynamically from JAR files at runtime.
 *
 * <p>Usage:
 * <pre>{@code
 * DynamicNodeLoader loader = new DynamicNodeLoader(registry, dispatcher);
 * loader.loadJar(new File("my-custom-nodes.jar"));
 * // Now nodes from the JAR are registered and available
 * }</pre>
 *
 * <p>The JAR must contain:
 * <ul>
 *   <li>A {@link NodeContributor} implementation</li>
 *   <li>{@code META-INF/services/de.augmentia.qoc.workflowrunner.registry.NodeContributor}
 *       listing the contributor class</li>
 * </ul>
 *
 * <p>Node types must also be declared in {@code node_registry.yaml} or registered
 * via {@link NodeRegistry#registerDynamic(String, String, String, String)}.</p>
 */
public final class DynamicNodeLoader {

    private final NodeRegistry registry;
    private final NodeDispatcher dispatcher;
    private final java.util.List<URLClassLoader> loaders = new java.util.ArrayList<>();

    public DynamicNodeLoader(NodeRegistry registry, NodeDispatcher dispatcher) {
        this.registry = registry;
        this.dispatcher = dispatcher;
    }

    /**
     * Load a JAR file and register all NodeContributors found via ServiceLoader.
     *
     * @param jarFile the JAR file to load
     * @return set of contributor IDs that were registered
     */
    public Set<String> loadJar(File jarFile) {
        if (jarFile == null || !jarFile.exists() || !jarFile.isFile()) {
            throw new IllegalArgumentException("JAR file not found: " + jarFile);
        }
        try {
            URL url = jarFile.toURI().toURL();
            URLClassLoader loader = new URLClassLoader(new URL[]{url}, getClass().getClassLoader());
            loaders.add(loader);

            ServiceLoader<NodeContributor> sl = ServiceLoader.load(NodeContributor.class, loader);
            Set<String> registered = new java.util.LinkedHashSet<>();
            for (NodeContributor contributor : sl) {
                if (!contributor.enabled()) continue;
                try {
                    contributor.register(registry, dispatcher);
                    registered.add(contributor.contributorId());
                } catch (Throwable e) {
                    System.err.println("Failed to register contributor " + contributor.contributorId() + ": " + e.getMessage());
                }
            }
            return registered;
        } catch (Exception e) {
            throw new RuntimeException("Failed to load JAR: " + jarFile, e);
        }
    }

    /**
     * Load multiple JAR files.
     */
    public Set<String> loadJars(File... jarFiles) {
        Set<String> all = new java.util.LinkedHashSet<>();
        for (File f : jarFiles) {
            all.addAll(loadJar(f));
        }
        return all;
    }

    /**
     * Load all JARs from a directory.
     */
    public Set<String> loadDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) {
            throw new IllegalArgumentException("Not a directory: " + dir);
        }
        File[] jars = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".jar"));
        if (jars == null) return Set.of();
        return loadJars(jars);
    }

    /**
     * Close all class loaders.
     */
    public void close() {
        for (URLClassLoader loader : loaders) {
            try { loader.close(); } catch (Exception ignored) {}
        }
        loaders.clear();
    }

    /**
     * Get the number of loaded JARs.
     */
    public int loadedJarCount() {
        return loaders.size();
    }
}