package de.augmentia.oc.engine.runtime.tool.contrib;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.port.world.ProcessRunner;
import de.augmentia.oc.engine.core.wiring.ToolContributor;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.runtime.tool.meta.WorktreeTool;

import java.nio.file.Path;
import java.util.function.Consumer;

public final class WorktreeToolContributor implements ToolContributor {

    @Override
    public void register(ToolContributorContext context,
                        Consumer<ToolDefinition> sink) {
        ProcessRunner processRunner = context.dependencies().processRunner();
        if (processRunner == null) return;

        boolean enabled = Boolean.parseBoolean(
                System.getProperty("engine.worktree.enabled",
                        System.getenv().getOrDefault("ENGINE_WORKTREE_ENABLED", "false")));
        if (!enabled) return;

        Path workspace = context.workspace();
        if (!WorktreeTool.available(processRunner, workspace)) return;

        WorktreeTool worktrees = new WorktreeTool(processRunner, workspace);
        sink.accept(WorktreeTool.create(worktrees));
        sink.accept(WorktreeTool.list(worktrees));
        sink.accept(WorktreeTool.remove(worktrees));
    }
}
