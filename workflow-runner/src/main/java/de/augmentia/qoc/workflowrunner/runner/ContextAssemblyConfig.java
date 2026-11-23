package de.augmentia.qoc.workflowrunner.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads context-assembly block selection from a YAML file, with fallback to
 * the built-in policy definitions when the file is missing or unreadable.
 */
public final class ContextAssemblyConfig {

    private ContextAssemblyConfig() {}

    public static Map<String, List<String>> load(Path yamlPath) {
        if (yamlPath == null || !Files.isRegularFile(yamlPath)) return null;
        try (InputStream in = Files.newInputStream(yamlPath)) {
            YAMLMapper mapper = new YAMLMapper();
            JsonNode root = mapper.readTree(in);
            if (root == null || !root.isObject()) return null;
            Map<String, List<String>> out = new LinkedHashMap<>();
            root.fields().forEachRemaining(e -> {
                List<String> blocks = new ArrayList<>();
                if (e.getValue().isArray()) for (JsonNode x : e.getValue()) blocks.add(x.asText());
                out.put(e.getKey(), blocks);
            });
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    public static Map<String, List<String>> loadClasspath(String resource) {
        if (resource == null || resource.isBlank()) return null;
        String name = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream in = ContextAssemblyConfig.class.getResourceAsStream(name)) {
            if (in == null) return null;
            YAMLMapper mapper = new YAMLMapper();
            JsonNode root = mapper.readTree(in);
            if (root == null || !root.isObject()) return null;
            Map<String, List<String>> out = new LinkedHashMap<>();
            root.fields().forEachRemaining(e -> {
                List<String> blocks = new ArrayList<>();
                if (e.getValue().isArray()) for (JsonNode x : e.getValue()) blocks.add(x.asText());
                out.put(e.getKey(), blocks);
            });
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        }
    }
}