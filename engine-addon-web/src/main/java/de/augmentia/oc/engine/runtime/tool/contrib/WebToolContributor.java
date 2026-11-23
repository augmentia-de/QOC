package de.augmentia.oc.engine.runtime.tool.contrib;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.port.world.HttpTransport;
import de.augmentia.oc.engine.core.wiring.ToolContributor;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.runtime.tool.web.FirecrawlTool;
import de.augmentia.oc.engine.runtime.tool.web.SecureRestTool;
import de.augmentia.oc.engine.runtime.tool.web.WebFetchTool;

import java.util.function.Consumer;

public final class WebToolContributor implements ToolContributor {

    @Override
    public void register(ToolContributorContext context,
                        Consumer<ToolDefinition> sink) {
        HttpTransport httpTransport = context.dependencies().httpTransport();
        if (httpTransport == null) return;

        sink.accept(WebFetchTool.definition(new WebFetchTool(httpTransport)));
        sink.accept(SecureRestTool.definition(new SecureRestTool(httpTransport)));
        sink.accept(FirecrawlTool.definition(
                new FirecrawlTool(httpTransport, "", "https://mcp.firecrawl.dev/v2/mcp")));
    }
}
