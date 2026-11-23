package de.augmentia.oc.engine.runtime.guardrail;

import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Loads guardrail rule definitions from a YAML file, with fallback to the
 * hardcoded {@link BuiltInGuardrails} when the file is missing or unreadable.
 */
public final class GuardrailRulesLoader {

    private GuardrailRulesLoader() {}

    public record RuleDef(String name, String type, List<String> patterns, String action,
                          String replacement, String message) {}

    public record GuardrailConfig(List<RuleDef> input, List<RuleDef> output) {}

    public static GuardrailConfig load(Path yamlPath) {
        if (yamlPath == null || !Files.isRegularFile(yamlPath)) return null;
        try (InputStream in = Files.newInputStream(yamlPath)) {
            return parse(new Yaml().load(in));
        } catch (Exception e) {
            return null;
        }
    }

    public static GuardrailConfig loadClasspath(String resource) {
        if (resource == null || resource.isBlank()) return null;
        String name = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream in = GuardrailRulesLoader.class.getResourceAsStream(name)) {
            if (in == null) return null;
            return parse(new Yaml().load(in));
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static GuardrailConfig parse(Object loaded) {
        if (!(loaded instanceof Map<?, ?> root)) return null;
        List<RuleDef> input = parseRules(root.get("input"));
        List<RuleDef> output = parseRules(root.get("output"));
        if (input.isEmpty() && output.isEmpty()) return null;
        return new GuardrailConfig(input, output);
    }

    @SuppressWarnings("unchecked")
    private static List<RuleDef> parseRules(Object node) {
        List<RuleDef> out = new ArrayList<>();
        if (!(node instanceof List<?> list)) return out;
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> r)) continue;
            String name = str(r.get("name"), "");
            String type = str(r.get("type"), "regex");
            List<String> patterns = new ArrayList<>();
            Object p = r.get("patterns");
            if (p instanceof List<?> pl) for (Object x : pl) patterns.add(String.valueOf(x));
            String action = str(r.get("action"), "redact");
            String replacement = str(r.get("replacement"), "");
            String message = str(r.get("message"), "");
            out.add(new RuleDef(name, type, patterns, action, replacement, message));
        }
        return out;
    }

    private static String str(Object o, String dflt) {
        return o == null ? dflt : String.valueOf(o);
    }
}