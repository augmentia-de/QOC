package de.augmentia.qoc.workflowrunner.registry;

/**
 * Generic SPI: a host component contributes node descriptors (not handlers)
 * to the catalog. The Quarkus host merges these registries into its live
 * {@link NodeTypeCatalog} without importing the contributing module.
 */
public interface NodeRegistryContributor {

    NodeRegistry registry();
}
