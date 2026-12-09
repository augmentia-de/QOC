package de.augmentia.qoc.team.quarkus;

import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.workflow.TeamNodeFactory;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryContributor;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Produces the generic node SPIs the app consumes. The app never imports a
 * team class: it injects {@code Instance<NodeContributor>} and
 * {@code Instance<NodeRegistryContributor>}.
 */
@ApplicationScoped
public class TeamNodeContributors {

    @Inject
    TeamFacade team;

    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false")
    boolean enabled;

    @Produces
    @ApplicationScoped
    public NodeContributor teamNodeContributor() {
        return TeamNodeFactory.contributor(team, () -> enabled);
    }

    @Produces
    @ApplicationScoped
    public NodeRegistryContributor teamNodeRegistry() {
        return TeamNodeFactory.registryContributor(() -> enabled);
    }
}
