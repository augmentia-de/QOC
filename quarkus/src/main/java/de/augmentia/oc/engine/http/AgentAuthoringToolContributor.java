package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;
import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

import java.lang.reflect.Method;

/**
 * Contributes {@code agent_create}/{@code agent_list} from the
 * engine-addon-agent-authoring jar. Reflection keeps the quarkus module free
 * of a compile-time dependency on the addon, so the native-core profile can
 * omit it (the tools then simply do not exist).
 */
@ApplicationScoped
@IfBuildProperty(name = "engine.addon.agent-authoring.enabled", stringValue = "true", enableIfMissing = true)
public class AgentAuthoringToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        if (context.engine().agentCatalogue == null) return;
        AgentAuthoringPort port = new AgentCatalogueAuthoringPort(context.engine().agentCatalogue);
        register(registry, "de.augmentia.oc.engine.runtime.tool.agent.AgentCreateTool", port);
        register(registry, "de.augmentia.oc.engine.runtime.tool.agent.AgentListTool", port);
    }

    private static void register(ToolRegistry registry, String className, AgentAuthoringPort port) {
        try {
            Class<?> toolClass = Class.forName(className);
            Method definition = toolClass.getMethod("definition", AgentAuthoringPort.class);
            Object tool = definition.invoke(null, port);
            if (tool instanceof ToolDefinition td) registry.register(td);
        } catch (ClassNotFoundException e) {
            // Addon not on the classpath (native-core).
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("agent-authoring addon failed to register " + className, e);
        }
    }
}
