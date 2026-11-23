package de.augmentia.oc.engine.runtime.tool.undo;

import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.Conversation;
import de.augmentia.oc.engine.core.port.store.Journal;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime;

import java.util.Set;
import java.util.function.Supplier;

/**
 * SPI for the optional undo tool family.
 *
 * <p>The core engine has no compile-time dependency on undo implementations.
 * A runtime discovers exactly one enabled {@code UndoSupport} through
 * {@link java.util.ServiceLoader}; without one (for example in the
 * {@code native-core} profile) undo tools are simply not registered.</p>
 *
 * <p>Implementations are stateful: {@link #initialize} is called once when the
 * tool registry is first populated, {@link #rebuild} after every reload, and
 * {@link #toolNames()} reports the generated {@code undo_<tool>} names so
 * ephemeral tool snapshots can exclude them.</p>
 */
public interface UndoSupport {

    /** Whether this implementation should be used in the current build. */
    default boolean enabled() { return true; }

    /**
     * Binds the support to the live engine objects and registers undo tools
     * for all forward tools that declare an {@code UndoSpec}.
     */
    void initialize(ToolRegistry registry, Conversation conversation, Journal journal,
                    Supplier<ToolRuntime> toolRuntimeSupplier, Clock clock);

    /** Rebuilds the undo index and registers tools added since the last call. */
    void rebuild();

    /** Effective names of all generated undo tools. */
    Set<String> toolNames();
}
