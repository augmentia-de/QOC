package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.mcp.McpResourceTools;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;


import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class McpToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        if (context.engine().mcp() == null || context.engine().mcp().manager() == null) return;
        registry.register(McpResourceTools.list(context.engine().mcp().manager()));
        registry.register(McpResourceTools.read(context.engine().mcp().manager()));
    }
}
