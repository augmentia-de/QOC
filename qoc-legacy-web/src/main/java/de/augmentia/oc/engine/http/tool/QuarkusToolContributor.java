package de.augmentia.oc.engine.http.tool;

import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

/**
 * Quarkus-side tool family. Implementations are CDI beans and may be gated with
 * {@code @IfBuildProperty} for build-time selection.
 */
public interface QuarkusToolContributor {

    void register(ToolRegistry registry, QuarkusToolContext context);
}
