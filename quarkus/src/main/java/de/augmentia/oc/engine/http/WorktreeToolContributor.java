package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
@IfBuildProperty(name = "engine.worktree.enabled", stringValue = "true", enableIfMissing = true)
public class WorktreeToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        Engine engine = context.engine();
        if (engine.config == null || !engine.config.worktreeEnabled()) return;
        try {
            Class<?> worktreeClass = Class.forName("de.augmentia.oc.engine.runtime.tool.meta.WorktreeTool");
            java.lang.reflect.Method available = worktreeClass.getMethod("available",
                    de.augmentia.oc.engine.core.port.world.ProcessRunner.class, java.nio.file.Path.class);
            Object isAvailable = available.invoke(null, context.processRunner(), context.workspacePath());
            if (!Boolean.TRUE.equals(isAvailable)) return;

            Object worktree = worktreeClass.getConstructor(
                    de.augmentia.oc.engine.core.port.world.ProcessRunner.class, java.nio.file.Path.class)
                    .newInstance(context.processRunner(), context.workspacePath());
            java.lang.reflect.Method create = worktreeClass.getMethod("create", worktreeClass);
            java.lang.reflect.Method list = worktreeClass.getMethod("list", worktreeClass);
            java.lang.reflect.Method remove = worktreeClass.getMethod("remove", worktreeClass);

            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) create.invoke(null, worktree));
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) list.invoke(null, worktree));
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) remove.invoke(null, worktree));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            Engine.LOG.debugf("Worktree addon not available: %s", ignored);
        }
    }
}