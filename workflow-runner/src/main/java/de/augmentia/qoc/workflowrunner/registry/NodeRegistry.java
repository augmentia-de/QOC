package de.augmentia.qoc.workflowrunner.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Registry of canonical node IDs with alias resolution.
 *
 * <p>Loads {@code node_registry.yaml} (or a supplied path). Unknown IDs and
 * dangling references are rejected at load time.</p>
 */
public final class NodeRegistry {

    private final Map<String, NodeDescriptor> byId = new LinkedHashMap<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();

    private NodeRegistry() {}

    public static NodeRegistry empty() { return new NodeRegistry(); }

    public static NodeRegistry load(Path path) throws IOException {
        NodeRegistry reg = new NodeRegistry();
        if (path == null || !Files.exists(path)) return reg;
        try (InputStream in = Files.newInputStream(path)) {
            return load(in);
        }
    }

    public static NodeRegistry load(InputStream in) throws IOException {
        NodeRegistry reg = new NodeRegistry();
        YAMLMapper mapper = new YAMLMapper();
        JsonNode root = mapper.readTree(in);
        if (root == null || !root.isObject()) return reg;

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
                        readStringList(n.get("allowedStatuses"))
                );
                reg.byId.put(id, desc);
            }
        }

        JsonNode aliasNode = root.get("aliases");
        if (aliasNode != null && aliasNode.isObject()) {
            aliasNode.fields().forEachRemaining(e -> {
                if (e.getValue().isTextual()) {
                    reg.aliases.put(e.getKey(), e.getValue().asText());
                }
            });
        }

        // Validate aliases point to known ids
        for (Map.Entry<String, String> a : reg.aliases.entrySet()) {
            if (!reg.byId.containsKey(a.getValue())) {
                throw new IllegalStateException("Alias '" + a.getKey()
                        + "' points to unknown node id '" + a.getValue() + "'");
            }
        }
        return reg;
    }

    /**
     * Register a node type dynamically (e.g. from a JAR loaded at runtime).
     * This allows the GraphCompiler to accept workflows using dynamically loaded node types.
     */
    public void registerDynamic(String id, String type, String displayName, String description) {
        if (id == null || id.isBlank()) return;
        if (byId.containsKey(id)) return; // already registered
        NodeDescriptor desc = new NodeDescriptor(id, type, displayName, description, null, null, null, List.of());
        byId.put(id, desc);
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
        return find(id).isPresent();
    }

    public Set<String> ids() { return Collections.unmodifiableSet(byId.keySet()); }
    public Collection<NodeDescriptor> descriptors() { return Collections.unmodifiableCollection(byId.values()); }
    public Map<String, String> aliases() { return Collections.unmodifiableMap(aliases); }
    public int size() { return byId.size(); }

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
}