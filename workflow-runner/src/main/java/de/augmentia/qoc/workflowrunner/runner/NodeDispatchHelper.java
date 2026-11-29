package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared helper methods for node dispatch.
 * Used by both core and factory modules.
 */
public final class NodeDispatchHelper {

    private NodeDispatchHelper() {}

    public static Map<String, Object> mcpOptions(WorkflowDefinition.Node node, String input) {
        return mcpOptions(node, input, null);
    }

    public static Map<String, Object> mcpOptions(WorkflowDefinition.Node node, String input, WorkflowContext ctx) {
        Map<String, Object> options = new LinkedHashMap<>();
        Object parsed = tryParseJson(input);
        if (parsed instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    options.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        }
        if (ctx != null) {
            Object overrides = ctx.getState("_mcpOverrides");
            if (overrides instanceof Map<?, ?> om) {
                for (Map.Entry<?, ?> e : om.entrySet()) {
                    if (e.getKey() != null) options.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
        }
        if (node != null && node.data() != null && node.data().mcpArgs() != null) {
            options.putAll(node.data().mcpArgs());
        }
        return options;
    }

    public static Object optAny(Map<String, Object> options, String... names) {
        if (options == null || names == null) return null;
        for (String name : names) {
            if (name != null && options.containsKey(name)) return options.get(name);
        }
        return null;
    }

    public static Path workspace(Map<String, Object> options) {
        String value = str(optAny(options, "workspace_path", "workspacePath", "workspace"), "");
        if (value.isBlank()) {
            value = System.getProperty("engine.workspace", "").trim();
        }
        if (value.isBlank()) {
            value = System.getenv().getOrDefault("ENGINE_WORKSPACE", "").trim();
        }
        if (value.isBlank()) {
            value = "./workspace";
        }
        return Path.of(value).toAbsolutePath().normalize();
    }

    public static String str(Object value, String defaultValue) {
        if (value == null) return defaultValue;
        String s = String.valueOf(value).trim();
        return s.isBlank() ? defaultValue : s;
    }

    public static List<String> strList(Object value) {
        if (value == null) return List.of();
        if (value instanceof List<?> list) {
            List<String> out = new java.util.ArrayList<>();
            for (Object item : list) {
                if (item != null) out.add(String.valueOf(item));
            }
            return out;
        }
        if (value instanceof String s && !s.isBlank()) {
            return java.util.Arrays.stream(s.split(","))
                    .map(String::trim).filter(t -> !t.isEmpty()).toList();
        }
        return List.of();
    }

    public static Object tryParseJson(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(text, Object.class);
        } catch (Exception e) {
            return null;
        }
    }

    public static String renderValue(Object value) {
        if (value == null) return "";
        if (value instanceof Map<?, ?> m) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(e.getKey()).append("=").append(renderValue(e.getValue()));
            }
            sb.append("}");
            return sb.toString();
        }
        if (value instanceof List<?> l) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object item : l) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(renderValue(item));
            }
            sb.append("]");
            return sb.toString();
        }
        return String.valueOf(value);
    }

    public static Map<String, String> stringMap(Object value) {
        Object mapValue = value;
        if (mapValue instanceof String text) {
            Object parsed = tryParseJson(text);
            if (parsed != null) mapValue = parsed;
        }
        if (!(mapValue instanceof Map<?, ?> map)) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            out.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
        }
        return out;
    }
}