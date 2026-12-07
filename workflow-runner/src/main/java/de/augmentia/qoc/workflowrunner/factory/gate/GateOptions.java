package de.augmentia.qoc.workflowrunner.factory.gate;

import com.fasterxml.jackson.databind.JsonNode;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared option parsing for the deterministic gate nodes.
 *
 * <p>A gate node receives its inputs from two places: the {@code args} of
 * the node data (static configuration) and the JSON-encoded input produced by
 * the previous node (runtime data). Both are merged into one option map.</p>
 */
public final class GateOptions {

    private GateOptions() {}

    /** Merges the input JSON and the node's args into one option map. */
    public static Map<String, Object> from(WorkflowDefinition.Node node, String input) {
        return from(node, input, null);
    }

    public static Map<String, Object> from(WorkflowDefinition.Node node, String input, WorkflowContext ctx) {
        Map<String, Object> options = new LinkedHashMap<>();
        Object parsed = tryParseJson(input);
        if (parsed instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    options.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        }
        // Priority 2: overrides from parent workflow (passed via _mcpOverrides)
        if (ctx != null) {
            Object overrides = ctx.getState("_mcpOverrides");
            if (overrides instanceof Map<?, ?> om) {
                for (Map.Entry<?, ?> e : om.entrySet()) {
                    if (e.getKey() != null) options.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
        }
        // Priority 1: node-specific args (highest priority). Resolve runtime
        // placeholders (${node.output.field}) before the deterministic gate
        // interprets paths or identifiers.
        if (node != null && node.data() != null && node.data().args() != null) {
            Object resolved = de.augmentia.qoc.workflowrunner.runner.TemplateResolver
                    .resolveDeep(node.data().args(), ctx);
            if (resolved instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null) {
                        options.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
            }
        }
        return options;
    }

    public static Object opt(Map<String, Object> options, String... names) {
        if (options == null || names == null) return null;
        for (String name : names) {
            if (name != null && options.containsKey(name)) return options.get(name);
        }
        return null;
    }

    public static String string(Map<String, Object> options, String... names) {
        Object value = opt(options, names);
        if (value == null) return "";
        String text = String.valueOf(value).trim();
        return text;
    }

    public static List<String> stringList(Map<String, Object> options, String... names) {
        Object value = opt(options, names);
        if (value == null) return List.of();
        if (value instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object item : list) {
                if (item != null) out.add(String.valueOf(item));
            }
            return out;
        }
        if (value instanceof String s && !s.isBlank()) {
            return List.of(s.split(","))
                    .stream().map(String::trim).filter(t -> !t.isEmpty()).toList();
        }
        if (value instanceof JsonNode node && node.isArray()) {
            List<String> out = new ArrayList<>();
            for (JsonNode item : node) {
                if (!item.isNull()) out.add(item.asText());
            }
            return out;
        }
        return List.of();
    }

    public static int intValue(Map<String, Object> options, String name, int defaultValue) {
        Object value = opt(options, name);
        if (value instanceof Number n) return n.intValue();
        if (value instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (value instanceof JsonNode n && n.isNumber()) return n.asInt();
        return defaultValue;
    }

    public static double doubleValue(Map<String, Object> options, String name, double defaultValue) {
        Object value = opt(options, name);
        if (value instanceof Number n) return n.doubleValue();
        if (value instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (value instanceof JsonNode n && n.isNumber()) return n.asDouble();
        return defaultValue;
    }

    public static boolean boolValue(Map<String, Object> options, String name, boolean defaultValue) {
        Object value = opt(options, name);
        if (value instanceof Boolean b) return b;
        if (value instanceof String s) {
            String t = s.trim().toLowerCase(java.util.Locale.ROOT);
            if ("true".equals(t) || "1".equals(t) || "yes".equals(t)) return true;
            if ("false".equals(t) || "0".equals(t) || "no".equals(t)) return false;
        }
        if (value instanceof Number n) return n.intValue() != 0;
        if (value instanceof JsonNode n) {
            if (n.isBoolean()) return n.asBoolean();
            if (n.isNumber()) return n.asInt() != 0;
        }
        return defaultValue;
    }

    public static Path workspace(Map<String, Object> options) {
        String value = workspaceString(options, "workspace_path", "workspacePath", "workspace");
        if (value.isBlank()) value = System.getProperty("engine.workspace", "").trim();
        if (value.isBlank()) {
            value = System.getenv().getOrDefault("ENGINE_WORKSPACE", "").trim();
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException("workspace_path is required");
        }
        return resolveAgainstWorkspaceRoot(Path.of(value));
    }

    /**
     * Resolves a workspace option to a path string. Supports both the legacy
     * string form ({@code "workspace_path": "/tmp/ws"}) and the envelope form
     * ({@code "workspace": {"repo_path": "/tmp/ws", "branch": "main"}}).
     */
    public static String workspaceString(Map<String, Object> options, String... names) {
        return workspaceValue(opt(options, names));
    }

    /** Extracts a path from a string, map, or Jackson object node. */
    public static String workspaceValue(Object value) {
        if (value == null) return "";
        if (value instanceof Map<?, ?> map) {
            for (String key : new String[]{"repo_path", "path", "workspace_path", "workspacePath", "workspace"}) {
                Object candidate = map.get(key);
                if (candidate == null || candidate instanceof Map<?, ?>) continue;
                String text = String.valueOf(candidate).trim();
                if (!text.isBlank()) return text;
            }
            return "";
        }
        if (value instanceof com.fasterxml.jackson.databind.JsonNode node) {
            for (String key : new String[]{"repo_path", "path", "workspace_path", "workspacePath", "workspace"}) {
                com.fasterxml.jackson.databind.JsonNode candidate = node.get(key);
                if (candidate != null && !candidate.isNull() && !candidate.isContainerNode()) {
                    String text = candidate.asText().trim();
                    if (!text.isBlank()) return text;
                }
            }
            return "";
        }
        return String.valueOf(value).trim();
    }

    /**
     * Resolves a relative workspace path against the configured engine
     * workspace (instead of the process working directory). Orchestrations can
     * therefore isolate services with {@code services/payment-service}.
     */
    public static Path resolveAgainstWorkspaceRoot(Path path) {
        if (path == null) return null;
        String root = System.getProperty("engine.workspace", "").trim();
        if (root.isBlank()) root = System.getenv().getOrDefault("ENGINE_WORKSPACE", "").trim();
        Path resolved = path;
        if (!resolved.isAbsolute()) {
            if (!root.isBlank()) resolved = Path.of(root).resolve(resolved);
        } else if (!root.isBlank()) {
            Path workspaceRoot = Path.of(root).toAbsolutePath().normalize();
            Path normalized = resolved.toAbsolutePath().normalize();
            if (!normalized.startsWith(workspaceRoot)) {
                throw new IllegalArgumentException("workspace path is outside the engine workspace: " + path);
            }
        }
        return resolved.toAbsolutePath().normalize();
    }

    public static Path resolve(Path workspace, String path) {
        if (path == null || path.isBlank()) return null;
        Path candidate = Path.of(path.trim());
        if (candidate.isAbsolute()) return candidate.normalize();
        return workspace.resolve(candidate).normalize();
    }

    public static String tail(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private static Object tryParseJson(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty() || !(t.startsWith("{") || t.startsWith("["))) return null;
        try {
            return WorkflowJson.mapper().readValue(t, Object.class);
        } catch (Exception e) {
            return null;
        }
    }
}