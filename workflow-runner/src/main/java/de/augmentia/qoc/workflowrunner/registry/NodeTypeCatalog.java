package de.augmentia.qoc.workflowrunner.registry;

import java.util.*;

/**
 * Immutable snapshot of the configured node types for one engine/run.
 *
 * <p>The catalog wraps a {@link NodeRegistry}; it deliberately does not own the
 * handler map. The dispatcher resolves {@link NodeDescriptor#effectiveHandler()}
 * against its own registered handlers, so a descriptor can only reference
 * handlers that are actually present in the process.</p>
 */
public final class NodeTypeCatalog {

    private final NodeRegistry registry;

    public NodeTypeCatalog(NodeRegistry registry) {
        this.registry = registry == null ? NodeRegistry.empty() : registry;
    }

    public static NodeTypeCatalog empty() {
        return new NodeTypeCatalog(NodeRegistry.empty());
    }

    public NodeRegistry registry() {
        return registry;
    }

    public Optional<NodeDescriptor> find(String id) {
        return registry.find(id);
    }

    /** Returns the descriptor for a canonical id or alias, or {@code null}. */
    public NodeDescriptor descriptor(String id) {
        return registry.find(id).orElse(null);
    }

    public String resolve(String id) {
        return registry.resolve(id);
    }

    public boolean contains(String id) {
        return registry.contains(id);
    }

    public boolean isEnabled(String id) {
        return registry.find(id).map(NodeDescriptor::enabled).orElse(false);
    }

    public Optional<String> handlerOf(String id) {
        return registry.handlerOf(id);
    }

    public Map<String, Object> defaultsOf(String id) {
        return registry.defaultsOf(id);
    }

    public Set<String> ids() {
        return registry.activeIds();
    }

    public Set<String> aliases() {
        Set<String> out = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : registry.aliases().entrySet()) {
            if (isEnabled(entry.getValue())) out.add(entry.getKey());
        }
        return Collections.unmodifiableSet(out);
    }

    public Map<String, String> aliasMap() {
        return registry.aliases();
    }

    public Collection<NodeDescriptor> descriptors() {
        return registry.activeDescriptors();
    }

    public int size() {
        return registry.activeIds().size();
    }

    /**
     * Returns descriptors whose handler is not part of the supplied handler set.
     * Disabled descriptors are ignored: they are allowed to reference handlers
     * from an optional contributor that is currently switched off.
     */
    public List<String> missingHandlers(Set<String> handlerIds) {
        if (handlerIds == null) handlerIds = Set.of();
        List<String> missing = new ArrayList<>();
        for (NodeDescriptor descriptor : registry.activeDescriptors()) {
            if (!handlerIds.contains(descriptor.effectiveHandler())) {
                missing.add(descriptor.id() + " -> " + descriptor.effectiveHandler());
            }
        }
        return missing;
    }
}
