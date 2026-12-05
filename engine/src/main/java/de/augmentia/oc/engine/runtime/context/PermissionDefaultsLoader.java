package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Rule;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Loads permission-default rule sets from a YAML file, with fallback to the
 * hardcoded {@link ContextBuilder} defaults when the file is missing or
 * unreadable.
 */
public final class PermissionDefaultsLoader {

    private static final Logger LOG = Logger.getLogger(PermissionDefaultsLoader.class.getName());

    private PermissionDefaultsLoader() {}

    public static Map<String, List<Rule>> load(Path yamlPath) {
        if (yamlPath == null || !Files.isRegularFile(yamlPath)) return null;
        try (InputStream in = Files.newInputStream(yamlPath)) {
            return parse(yaml().load(in));
        } catch (Exception e) {
            LOG.warning("cannot load permission defaults from " + yamlPath + ": " + e.getMessage());
            return null;
        }
    }

    public static Map<String, List<Rule>> loadClasspath(String resource) {
        if (resource == null || resource.isBlank()) return null;
        String name = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream in = PermissionDefaultsLoader.class.getResourceAsStream(name)) {
            if (in == null) return null;
            return parse(yaml().load(in));
        } catch (Exception e) {
            LOG.warning("cannot load classpath permission defaults " + name + ": " + e.getMessage());
            return null;
        }
    }

    private static Yaml yaml() {
        return new Yaml(new SafeConstructor(new LoaderOptions()));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<Rule>> parse(Object loaded) {
        if (!(loaded instanceof Map<?, ?> root)) return null;
        Map<String, List<Rule>> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) root).entrySet()) {
            if (entry.getKey() == null) continue;
            List<Rule> rules = new ArrayList<>();
            if (entry.getValue() instanceof List<?> list) {
                for (Object r : list) {
                    if (!(r instanceof Map<?, ?> rm)) continue;
                    String action = str(rm.get("action"), "*");
                    String resource = str(rm.get("resource"), "*");
                    String effectStr = str(rm.get("effect"), "ALLOW");
                    Effect effect = switch (effectStr.toUpperCase(java.util.Locale.ROOT)) {
                        case "DENY" -> Effect.DENY;
                        case "ASK" -> Effect.ASK;
                        case "ALLOW" -> Effect.ALLOW;
                        default -> {
                            LOG.warning("unknown permission effect '" + effectStr + "'; using DENY");
                            yield Effect.DENY;
                        }
                    };
                    rules.add(new Rule(action, resource, effect));
                }
            }
            out.put(String.valueOf(entry.getKey()), List.copyOf(rules));
        }
        return out.isEmpty() ? null : out;
    }

    private static String str(Object o, String dflt) {
        return o == null ? dflt : String.valueOf(o);
    }
}