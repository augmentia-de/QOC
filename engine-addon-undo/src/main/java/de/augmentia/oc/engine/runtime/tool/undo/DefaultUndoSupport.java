package de.augmentia.oc.engine.runtime.tool.undo;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.Conversation;
import de.augmentia.oc.engine.core.port.store.Journal;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Default {@link UndoSupport}: indexes forward tools with a declared undo
 * pattern and registers one {@code undo_<tool>} per pattern.
 */
public final class DefaultUndoSupport implements UndoSupport {

    private UndoRegistry undoRegistry;
    private UndoRuntime undoRuntime;
    private ToolRegistry registry;
    private final Set<String> toolNames = new LinkedHashSet<>();

    @Override
    public synchronized void initialize(ToolRegistry registry, Conversation conversation, Journal journal,
                                        Supplier<ToolRuntime> toolRuntimeSupplier, Clock clock) {
        this.registry = registry;
        this.undoRegistry = new UndoRegistry();
        this.undoRuntime = new UndoRuntime(conversation, journal, registry, undoRegistry,
                toolRuntimeSupplier, clock);
        rebuild();
    }

    @Override
    public synchronized void rebuild() {
        if (registry == null || undoRegistry == null || undoRuntime == null) return;
        undoRegistry.rebuildFrom(registry);
        Set<String> existing = new LinkedHashSet<>();
        for (ToolDefinition definition : registry.list()) {
            existing.add(definition.effectiveName());
        }
        for (ToolDefinition forward : new java.util.ArrayList<>(registry.list())) {
            forward.options().undo().ifPresent(spec -> {
                String name = UndoToolFactory.undoToolName(forward.effectiveName());
                if (existing.add(name)) {
                    registry.register(UndoToolFactory.create(forward, spec, undoRuntime));
                    toolNames.add(name);
                }
            });
        }
    }

    @Override
    public synchronized Set<String> toolNames() {
        return Set.copyOf(toolNames);
    }
}
