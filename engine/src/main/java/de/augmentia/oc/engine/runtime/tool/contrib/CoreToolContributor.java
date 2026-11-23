package de.augmentia.oc.engine.runtime.tool.contrib;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.core.wiring.ToolContributor;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.core.wiring.ToolDependencies;
import de.augmentia.oc.engine.runtime.tool.fs.EditTool;
import de.augmentia.oc.engine.runtime.tool.fs.FileAccess;
import de.augmentia.oc.engine.runtime.tool.fs.GlobTool;
import de.augmentia.oc.engine.runtime.tool.fs.GrepTool;
import de.augmentia.oc.engine.runtime.tool.fs.PatchTool;
import de.augmentia.oc.engine.runtime.tool.fs.ReadTool;
import de.augmentia.oc.engine.runtime.tool.fs.WriteTool;
import de.augmentia.oc.engine.runtime.tool.meta.TodoTool;
import de.augmentia.oc.engine.runtime.tool.shell.ProcessRegistry;
import de.augmentia.oc.engine.runtime.tool.shell.ProcessTool;
import de.augmentia.oc.engine.runtime.tool.shell.ShellTool;
import de.augmentia.oc.engine.runtime.tool.skill.SkillTool;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Core tool family that is always available in the engine.
 */
public final class CoreToolContributor implements ToolContributor {

    @Override
    public void register(ToolContributorContext context,
                        Consumer<ToolDefinition> sink) {
        Stores stores = context.stores();
        ToolDependencies deps = context.dependencies();
        PermissionGate gate = context.permissionGate();
        Path workspace = context.workspace();

        if (deps.fileSystem() != null) {
            var fileSystem = deps.fileSystem();
            var fileAccess = new FileAccess(fileSystem, workspace, workspace);
            sink.accept(ReadTool.definition(fileSystem, fileAccess, gate, stores.toolOutputs()));
            sink.accept(WriteTool.definition(fileSystem, fileAccess, gate));
            sink.accept(EditTool.definition(fileSystem, fileAccess, gate));
            sink.accept(GlobTool.definition(fileSystem, fileAccess, gate));
            sink.accept(GrepTool.definition(fileSystem, fileAccess, gate, stores.toolOutputs()));
            sink.accept(PatchTool.definition(fileSystem, fileAccess, gate));
        }

        var processRegistry = new ProcessRegistry();
        if (deps.processRunner() != null) {
            var processRunner = deps.processRunner();
            sink.accept(ShellTool.definition(
                    processRunner, workspace, workspace, null, gate, processRegistry));
        }
        sink.accept(ProcessTool.definition(processRegistry));

        var todoTool = new TodoTool();
        sink.accept(TodoTool.definition(todoTool));

        SkillCatalog emptySkillCatalog = SkillCatalog.empty();
        Function<de.augmentia.oc.engine.core.model.AgentId, List<de.augmentia.oc.engine.core.model.Rule>> skillRules =
                agentId -> List.of();
        sink.accept(SkillTool.definition(emptySkillCatalog, skillRules));
        sink.accept(SkillTool.listDefinition(emptySkillCatalog, skillRules));
    }
}
