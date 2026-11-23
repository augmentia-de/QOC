package de.augmentia.oc.engine.runtime.tool.agent;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.noop.NoOpAgentAuthoring;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;
import de.augmentia.oc.engine.core.wiring.ToolContributor;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;

import java.util.function.Consumer;

/**
 * Contributes {@code agent_create} and {@code agent_list} when the runtime
 * provides a real {@link AgentAuthoringPort}.
 *
 * <p>Gated by the system property / environment variable
 * {@code engine.addon.agent-authoring.enabled} (default {@code true}).</p>
 */
public final class AgentAuthoringToolContributor implements ToolContributor {

    @Override
    public void register(ToolContributorContext context, Consumer<ToolDefinition> sink) {
        if (!enabled()) return;
        AgentAuthoringPort port = context.extensions().agentAuthoring();
        if (port == null || port instanceof NoOpAgentAuthoring) return;
        ToolDefinition create = AgentCreateTool.definition(port);
        ToolDefinition list = AgentListTool.definition(port);
        if (create != null) sink.accept(create);
        if (list != null) sink.accept(list);
    }

    private static boolean enabled() {
        String value = System.getProperty("engine.addon.agent-authoring.enabled", "").trim();
        if (value.isEmpty()) {
            value = System.getenv().getOrDefault("ENGINE_ADDON_AGENT_AUTHORING_ENABLED", "").trim();
        }
        return value.isEmpty() || Boolean.parseBoolean(value);
    }
}
