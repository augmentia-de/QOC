package de.augmentia.qoc.workflowrunner.registry;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Registry of canonical node IDs, aliases and descriptors.
 *
 * <p>Loading a single file keeps the historical replace semantics used by
 * {@link NodeRegistryLoader#load(Path)}. {@link NodeTypeCatalogLoader} merges
 * the base registry with optional {@code node_types/*.yaml} fragments and an
 * explicit override file.</p>
 */
public final class NodeRegistry {

    private static final YAMLMapper YAML = new YAMLMapper();

    private final Map<String, NodeDescriptor> byId = new LinkedHashMap<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();

    private NodeRegistry() {}

    public static NodeRegistry empty() { return new NodeRegistry(); }

    public static NodeRegistry load(Path path) throws IOException {
        if (path == null || !Files.exists(path)) return empty();
        try (InputStream in = Files.newInputStream(path)) {
            return load(in);
        }
    }

    public static NodeRegistry load(InputStream in) throws IOException {
        NodeRegistry reg = new NodeRegistry();
        reg.read(in, false);
        reg.validate();
        return reg;
    }

    private void read(InputStream in, boolean allowOverride) throws IOException {
        JsonNode root = YAML.readTree(in);
        if (root == null || !root.isObject()) return;

        JsonNode nodes = root.get("nodes");
        if (nodes != null && nodes.isArray()) {
            for (JsonNode n : nodes) {
                String id = text(n, "id");
                if (id == null || id.isBlank()) continue;
                NodeDescriptor desc = new NodeDescriptor(
                        id,
                        text(n, "type"),
                        text(n, "displayName"),
                        text(n, "description"),
                        n.get("inputSchema"),
                        n.get("outputSchema"),
                        n.get("ui"),
                        readStringList(n.get("allowedStatuses")),
                        text(n, "handler"),
                        readObject(n.get("defaults")),
                        readStringList(n.get("aliases")),
                        readInt(n.get("version"), 1),
                        readBoolean(n.get("enabled"), true),
                        readBoolean(n.get("deprecated"), false)
                );
                register(desc, allowOverride);
            }
        }

        JsonNode aliasNode = root.get("aliases");
        if (aliasNode != null && aliasNode.isObject()) {
            aliasNode.fields().forEachRemaining(e -> {
                if (e.getValue().isTextual()) {
                    addAlias(e.getKey(), e.getValue().asText(), allowOverride);
                }
            });
        }
    }

    /**
     * Returns a new registry containing this registry's entries followed by
     * the other registry's entries.
     *
     * @param other        entries to merge
     * @param allowOverride when {@code true}, later entries replace earlier
     *                      descriptors/aliases; otherwise duplicates are an error
     */
    public NodeRegistry mergedWith(NodeRegistry other, boolean allowOverride) {
        NodeRegistry merged = copy();
        if (other == null) return merged;
        for (NodeDescriptor descriptor : other.byId.values()) {
            merged.register(descriptor, allowOverride);
        }
        for (Map.Entry<String, String> alias : other.aliases.entrySet()) {
            merged.addAlias(alias.getKey(), alias.getValue(), allowOverride);
        }
        merged.validate();
        return merged;
    }

    /**
     * Registers a descriptor. A duplicate ID is rejected unless
     * {@code allowOverride} is set.
     */
    public void register(NodeDescriptor descriptor, boolean allowOverride) {
        if (descriptor == null) return;
        if (byId.containsKey(descriptor.id()) && !allowOverride) {
            throw new IllegalStateException("Duplicate node id '" + descriptor.id() + "'");
        }
        byId.put(descriptor.id(), descriptor);
        for (String alias : descriptor.aliases()) {
            addAlias(alias, descriptor.id(), allowOverride);
        }
    }

    /**
     * Registers a node type dynamically (e.g. from a host extension).
     * This allows the GraphCompiler to accept workflows using dynamically
     * loaded node types. Existing IDs are left untouched.
     */
    public void registerDynamic(String id, String type, String displayName, String description) {
        if (id == null || id.isBlank()) return;
        if (byId.containsKey(id)) return;
        NodeDescriptor desc = new NodeDescriptor(id, type, displayName, description,
                null, null, null, List.of());
        register(desc, false);
    }

    /** Adds an alias. A duplicate alias or a collision with a canonical ID is rejected. */
    public void addAlias(String alias, String target, boolean allowOverride) {
        if (alias == null || alias.isBlank() || target == null || target.isBlank()) return;
        if (alias.equals(target)) {
            throw new IllegalStateException("Alias '" + alias + "' must not point to itself");
        }
        if (byId.containsKey(alias)) {
            throw new IllegalStateException("Alias '" + alias + "' collides with a node id");
        }
        if (aliases.containsKey(alias) && !aliasTargetsSame(alias, target) && !allowOverride) {
            throw new IllegalStateException("Duplicate alias '" + alias + "'");
        }
        aliases.put(alias, target);
    }

    /** Validates alias targets and canonical/alias collisions. */
    public void validate() {
        for (Map.Entry<String, String> a : aliases.entrySet()) {
            if (!byId.containsKey(a.getValue())) {
                throw new IllegalStateException("Alias '" + a.getKey()
                        + "' points to unknown node id '" + a.getValue() + "'");
            }
        }
        for (String id : byId.keySet()) {
            if (aliases.containsKey(id)) {
                throw new IllegalStateException("Alias '" + id + "' collides with a node id");
            }
        }
    }

    public Optional<NodeDescriptor> find(String id) {
        if (id == null) return Optional.empty();
        String canonical = aliases.getOrDefault(id, id);
        return Optional.ofNullable(byId.get(canonical));
    }

    public String resolve(String id) {
        if (id == null) return null;
        return aliases.getOrDefault(id, id);
    }

    public boolean contains(String id) {
        return find(id).map(NodeDescriptor::enabled).orElse(false);
    }

    public Optional<String> handlerOf(String id) {
        return find(id).map(NodeDescriptor::effectiveHandler);
    }

    public Map<String, Object> defaultsOf(String id) {
        return find(id).map(NodeDescriptor::defaults).orElse(Map.of());
    }

    public Set<String> ids() { return Collections.unmodifiableSet(byId.keySet()); }

    /** IDs whose descriptor is enabled. */
    public Set<String> activeIds() {
        Set<String> out = new LinkedHashSet<>();
        for (NodeDescriptor d : byId.values()) if (d.enabled()) out.add(d.id());
        return Collections.unmodifiableSet(out);
    }

    public Collection<NodeDescriptor> descriptors() {
        return Collections.unmodifiableCollection(byId.values());
    }

    public Collection<NodeDescriptor> activeDescriptors() {
        List<NodeDescriptor> out = new ArrayList<>();
        for (NodeDescriptor d : byId.values()) if (d.enabled()) out.add(d);
        return Collections.unmodifiableList(out);
    }

    public Map<String, String> aliases() { return Collections.unmodifiableMap(aliases); }
    public int size() { return byId.size(); }

    private NodeRegistry copy() {
        NodeRegistry copy = new NodeRegistry();
        copy.byId.putAll(byId);
        copy.aliases.putAll(aliases);
        return copy;
    }

    private boolean aliasTargetsSame(String alias, String target) {
        return Objects.equals(aliases.get(alias), target);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return (v != null && v.isTextual()) ? v.asText() : null;
    }

    private static List<String> readStringList(JsonNode n) {
        if (n == null || !n.isArray()) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonNode e : n) {
            if (e.isTextual()) out.add(e.asText());
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> readObject(JsonNode n) {
        if (n == null || !n.isObject()) return Map.of();
        return YAML.convertValue(n, new TypeReference<Map<String, Object>>() {});
    }

    private static int readInt(JsonNode n, int fallback) {
        return n != null && n.isInt() ? n.asInt() : fallback;
    }

    private static boolean readBoolean(JsonNode n, boolean fallback) {
        return n != null && n.isBoolean() ? n.asBoolean() : fallback;
    }
}
