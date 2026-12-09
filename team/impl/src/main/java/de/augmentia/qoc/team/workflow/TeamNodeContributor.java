package de.augmentia.qoc.team.workflow;

import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Contributes the team nodes. Created through
 * {@link TeamNodeFactory#contributor(TeamFacade, BooleanSupplier)}; there is no
 * ServiceLoader entry because the contributor needs a facade instance.
 */
final class TeamNodeContributor implements NodeContributor {

    private final TeamFacade team;
    private final BooleanSupplier enabled;

    TeamNodeContributor(TeamFacade team, BooleanSupplier enabled) {
        this.team = team;
        this.enabled = enabled == null ? () -> true : enabled;
    }

    @Override
    public String contributorId() {
        return "team";
    }

    @Override
    public String contributorDisplayName() {
        return "Team Nodes";
    }

    @Override
    public Set<String> contributedNodeIds() {
        return TeamNodeDescriptors.ids();
    }

    @Override
    public boolean enabled() {
        return team != null && enabled.getAsBoolean();
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_APPLY, TeamNodeHandlers.apply(team));
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_DISCUSS, TeamNodeHandlers.discuss(team));
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_DELEGATE, TeamNodeHandlers.delegate(team));
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_HIRE, TeamNodeHandlers.hire(team));
    }
}
