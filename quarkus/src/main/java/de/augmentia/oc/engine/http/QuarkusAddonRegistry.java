package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.port.store.ProvenanceStoreFactory;
import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.guardrail.GuardrailContributor;
import de.augmentia.oc.engine.runtime.resilience.DecisionSupport;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import de.augmentia.oc.engine.runtime.tool.undo.UndoSupport;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * Single Quarkus-side registration facade for addon tools. CDI contributors
 * stay independently build-time gated, but {@link Engine} no longer iterates
 * them itself and diagnostics have one authoritative list.
 */
@ApplicationScoped
public class QuarkusAddonRegistry {

    @Inject
    Instance<QuarkusToolContributor> contributors;

    /** Registers every active CDI contributor into the given tool registry. */
    public void registerTools(ToolRegistry registry, QuarkusToolContext context) {
        if (registry == null || context == null) {
            throw new IllegalArgumentException("registry and context must not be null");
        }
        for (QuarkusToolContributor contributor : contributors) {
            contributor.register(registry, context);
        }
    }

    /** Simple names of the active contributor beans, for diagnostics. */
    public List<String> toolContributors() {
        List<String> names = new ArrayList<>();
        for (QuarkusToolContributor contributor : contributors) {
            names.add(contributor.getClass().getSimpleName());
        }
        return List.copyOf(names);
    }

    /**
     * ServiceLoader-based addon families. They keep their own registration
     * path, but the admin diagnostics should show them alongside the CDI
     * contributors instead of hiding them.
     */
    public Map<String, List<String>> serviceLoaderAddons() {
        Map<String, List<String>> addons = new LinkedHashMap<>();
        addons.put("undo", names(ServiceLoader.load(UndoSupport.class)));
        addons.put("decision", names(ServiceLoader.load(DecisionSupport.class)));
        addons.put("provenance", names(ServiceLoader.load(ProvenanceStoreFactory.class)));
        addons.put("guardrails", names(ServiceLoader.load(GuardrailContributor.class)));
        return Map.copyOf(addons);
    }

    private static <T> List<String> names(ServiceLoader<T> loader) {
        List<String> names = new ArrayList<>();
        try {
            for (T provider : loader) names.add(provider.getClass().getSimpleName());
        } catch (java.util.ServiceConfigurationError | RuntimeException e) {
            names.add("error: " + e.getMessage());
        }
        return List.copyOf(names);
    }
}
