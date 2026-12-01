package de.augmentia.qoc.plugin.api;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

import java.util.List;

/**
 * Plugin contract for QOC apps (P0.5).
 *
 * <p>A plugin is a JAR on the build/runtime classpath that implements this
 * interface and registers itself via {@code META-INF/services/de.augmentia.qoc.plugin.api.QocPlugin}.</p>
 *
 * <p>Native compatibility: the plugin JAR must be a compile-time dependency of
 * the app. Runtime JAR loading ({@code DynamicNodeLoader}) is JVM-only.</p>
 */
public interface QocPlugin {
    String id();
    String version();
    default String engineRange() { return ">=1.0.0"; }
    default String apiVersion() { return "qoc.plugin/v1"; }

    void register(NodeRegistry registry, NodeDispatcher dispatcher);

    default List<UiContribution> ui() { return List.of(); }
    default List<NodeDescriptor> descriptors() { return List.of(); }
    default List<NodeContributor> contributors() { return List.of(); }
}
