package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
                if (entry.getKey() != null) options.put(String.valueOf(entry.getKey()), entry.getValue());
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
        if (node != null && node.data() != null && node.data().args() != null) {
            // Node args are configuration; runtime placeholders such as
            // ${interviewer.output.filename} must be resolved before a
            // deterministic handler turns them into file paths or content.
            Object resolved = TemplateResolver.resolveDeep(node.data().args(), ctx);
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

    public static Object optAny(Map<String, Object> options, String... names) {
        if (options == null || names == null) return null;
        for (String name : names) {
            if (name != null && options.containsKey(name)) return options.get(name);
        }
        return null;
    }

    public static Path workspace(Map<String, Object> options) {
        String value = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions
                .workspaceString(options, "workspace_path", "workspacePath", "workspace");
        if (value.isBlank()) value = System.getProperty("engine.workspace", "").trim();
        if (value.isBlank()) value = System.getenv().getOrDefault("ENGINE_WORKSPACE", "").trim();
        if (value.isBlank()) value = "./workspace";
        return de.augmentia.qoc.workflowrunner.factory.gate.GateOptions
                .resolveAgainstWorkspaceRoot(Path.of(value));
    }

    public static String str(Object value, String defaultValue) {
        if (value == null) return defaultValue;
        String s = String.valueOf(value).trim();
        return s.isBlank() ? defaultValue : s;
    }

    public static List<String> strList(Object value) {
        if (value == null) return List.of();
        if (value instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object item : list) if (item != null) out.add(String.valueOf(item));
            return out;
        }
        if (value instanceof String s && !s.isBlank()) {
            return java.util.Arrays.stream(s.split(",")).map(String::trim).filter(t -> !t.isEmpty()).toList();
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
}