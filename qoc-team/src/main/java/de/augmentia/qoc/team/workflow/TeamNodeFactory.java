package de.augmentia.qoc.team.workflow;

import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryContributor;

import java.util.function.BooleanSupplier;

/**
 * Public factory for the workflow adapters. The extension wires the returned
 * contributors as CDI beans; {@code quarkus} only sees the generic SPI.
 */
public final class TeamNodeFactory {

    private TeamNodeFactory() {
    }

    public static NodeContributor contributor(TeamFacade team, BooleanSupplier enabled) {
        return new TeamNodeContributor(team, enabled);
    }

    /** Descriptor contributor; returns an empty registry while the flag is off. */
    public static NodeRegistryContributor registryContributor(BooleanSupplier enabled) {
        return () -> enabled != null && !enabled.getAsBoolean()
                ? NodeRegistry.empty() : TeamNodeDescriptors.registry();
    }

    public static NodeRegistry registry() {
        return TeamNodeDescriptors.registry();
    }
}
