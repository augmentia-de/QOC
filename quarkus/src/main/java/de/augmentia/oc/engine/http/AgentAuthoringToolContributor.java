package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.agent.AgentCreateTool;
import de.augmentia.oc.engine.runtime.tool.agent.AgentListTool;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
@IfBuildProperty(name = "engine.addon.agent-authoring.enabled", stringValue = "true")
public class AgentAuthoringToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        if (context.engine().agentCatalogue == null) return;
        registry.register(AgentCreateTool.definition(context.engine().agentCatalogue, context.permissionGate()));
        registry.register(AgentListTool.definition(context.engine().agentCatalogue));
    }
}
