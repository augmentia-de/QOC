package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
@IfBuildProperty(name = "engine.addon.web.enabled", stringValue = "true", enableIfMissing = true)
public class WebToolContributor implements QuarkusToolContributor {

    @ConfigProperty(name = "engine.addon.web.securerest.enabled", defaultValue = "false")
    boolean securerestEnabled;

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        String firecrawlKey = context.engine().firecrawlApiKey == null ? "" : context.engine().firecrawlApiKey.orElse("");
        String firecrawlEndpoint = context.engine().firecrawlEndpoint == null ? "" : context.engine().firecrawlEndpoint;
        try {
            Class<?> firecrawlClass = Class.forName("de.augmentia.oc.engine.runtime.tool.web.FirecrawlTool");
            Class<?> webFetchClass = Class.forName("de.augmentia.oc.engine.runtime.tool.web.WebFetchTool");
            Class<?> secureRestClass = Class.forName("de.augmentia.oc.engine.runtime.tool.web.SecureRestTool");
            Class<?> transportClass = Class.forName("de.augmentia.oc.engine.core.port.world.HttpTransport");
            Class<?> jdkTransportClass = Class.forName("de.augmentia.oc.engine.adapter.net.JdkHttpTransport");

            Object transport = jdkTransportClass.getDeclaredConstructor().newInstance();
            Object firecrawl = firecrawlClass.getConstructor(transportClass, String.class, String.class)
                    .newInstance(transport, firecrawlKey, firecrawlEndpoint == null || firecrawlEndpoint.isBlank()
                            ? "https://mcp.firecrawl.dev/v2/mcp" : firecrawlEndpoint);
            Object firecrawlDefinition = firecrawlClass.getMethod("definition", firecrawlClass).invoke(null, firecrawl);
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) firecrawlDefinition);

            Object transport2 = jdkTransportClass.getDeclaredConstructor().newInstance();
            Object webFetch = webFetchClass.getConstructor(transportClass).newInstance(transport2);
            Object webFetchDefinition = webFetchClass.getMethod("definition", webFetchClass).invoke(null, webFetch);
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) webFetchDefinition);

            if (securerestEnabled) {
                Object transport3 = jdkTransportClass.getDeclaredConstructor().newInstance();
                Object secureRest = secureRestClass.getConstructor(transportClass).newInstance(transport3);
                Object secureRestDefinition = secureRestClass.getMethod("definition", secureRestClass).invoke(null, secureRest);
                registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) secureRestDefinition);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            Engine.LOG.debugf("Web addon not available: %s", ignored);
        }
    }
}