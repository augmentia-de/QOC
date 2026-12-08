package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;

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
}
