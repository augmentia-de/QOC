package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class MemoryToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        if (!context.engine().isMemoryEnabled()) return;
        de.augmentia.oc.engine.core.port.store.MemoryStore memoryStore = context.engine().memoryStore();
        if (memoryStore == null) return;

        try {
            Class<?> writeClass = Class.forName("de.augmentia.oc.engine.runtime.tool.memory.MemoryWriteTool");
            Class<?> queryClass = Class.forName("de.augmentia.oc.engine.runtime.tool.memory.MemoryQueryTool");
            Class<?> storeClass = Class.forName("de.augmentia.oc.engine.core.port.store.MemoryStore");
            Class<?> gateClass = Class.forName("de.augmentia.oc.engine.core.contract.permission.PermissionGate");

            Object writeDef = writeClass.getMethod("definition", storeClass, gateClass)
                    .invoke(null, memoryStore, context.permissionGate());
            Object queryDef = queryClass.getMethod("definition", storeClass, gateClass)
                    .invoke(null, memoryStore, context.permissionGate());

            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) writeDef);
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) queryDef);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            Engine.LOG.debugf("Memory addon not available: %s", ignored);
        }
    }
}
