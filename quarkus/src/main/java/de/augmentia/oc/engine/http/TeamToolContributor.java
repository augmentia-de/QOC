package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import de.augmentia.qoc.team.api.TeamFacade;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Registers the team tools only when the facade is present and the flag is on.
 * {@code team_create} is deliberately absent: creating a team is a person
 * decision over HTTP, not a chat tool.
 */
@ApplicationScoped
public class TeamToolContributor implements QuarkusToolContributor {

    @Inject
    Instance<TeamFacade> team;

    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false")
    boolean enabled;

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        if (!enabled || team == null || !team.isResolvable()) return;
        for (ToolDefinition definition : TeamTools.definitions(team.get(), context)) {
            registry.register(definition);
        }
    }
}
