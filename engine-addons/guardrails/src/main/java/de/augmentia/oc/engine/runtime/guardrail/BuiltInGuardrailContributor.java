package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Guardrail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Contributes the built-in guardrails and, when configured, additional
 * regex-based guardrails loaded from {@code guardrails.yaml}.
 *
 * <p>Resolution order for the YAML file: the system property
 * {@code engine.guardrails.rules.path}, the environment variable
 * {@code ENGINE_GUARDRAILS_RULES_PATH}, then
 * {@code ${engine.factory.data-dir}/guardrails/guardrails.yaml}
 * ({@code ./factory-data} by default). Finally the classpath resource
 * {@code guardrails/guardrails.yaml} is used. A missing or invalid file
 * falls back silently to the hardcoded built-ins.</p>
 */
public final class BuiltInGuardrailContributor implements GuardrailContributor {

    @Override
    public void register(GuardrailRegistry registry) {
        for (String name : BuiltInGuardrails.availableNames()) {
            Guardrail g = BuiltInGuardrails.byName(name);
            if (g != null) registry.register(g);
        }
        GuardrailRulesLoader.GuardrailConfig config = loadConfig();
        if (config == null) return;
        for (YamlGuardrail guardrail : toGuardrails(config)) {
            registry.register(guardrail);
        }
    }

    private static GuardrailRulesLoader.GuardrailConfig loadConfig() {
        Path path = configuredPath();
        if (path != null && Files.isRegularFile(path)) {
            return GuardrailRulesLoader.load(path);
        }
        return GuardrailRulesLoader.loadClasspath("guardrails/guardrails.yaml");
    }

    private static Path configuredPath() {
        String explicit = System.getProperty("engine.guardrails.rules.path", "").trim();
        if (explicit.isEmpty()) {
            explicit = System.getenv().getOrDefault("ENGINE_GUARDRAILS_RULES_PATH", "").trim();
        }
        if (!explicit.isEmpty()) return Path.of(explicit);
        String dataDir = System.getProperty("engine.factory.data-dir", "").trim();
        if (dataDir.isEmpty()) {
            dataDir = System.getenv().getOrDefault("ENGINE_FACTORY_DATA_DIR", "./factory-data");
        }
        return Path.of(dataDir, "guardrails", "guardrails.yaml");
    }

    private static List<YamlGuardrail> toGuardrails(GuardrailRulesLoader.GuardrailConfig config) {
        Map<String, List<GuardrailRulesLoader.RuleDef>> input = group(config.input());
        Map<String, List<GuardrailRulesLoader.RuleDef>> output = group(config.output());
        Map<String, YamlGuardrail> byName = new LinkedHashMap<>();
        for (Map.Entry<String, List<GuardrailRulesLoader.RuleDef>> e : input.entrySet()) {
            byName.put(e.getKey(), new YamlGuardrail(e.getKey(), e.getValue(), List.of()));
        }
        for (Map.Entry<String, List<GuardrailRulesLoader.RuleDef>> e : output.entrySet()) {
            YamlGuardrail existing = byName.get(e.getKey());
            byName.put(e.getKey(), new YamlGuardrail(e.getKey(),
                    existing == null ? List.of() : existing.inputRules(), e.getValue()));
        }
        return new ArrayList<>(byName.values());
    }

    private static Map<String, List<GuardrailRulesLoader.RuleDef>> group(
            List<GuardrailRulesLoader.RuleDef> rules) {
        Map<String, List<GuardrailRulesLoader.RuleDef>> out = new LinkedHashMap<>();
        if (rules == null) return out;
        for (GuardrailRulesLoader.RuleDef rule : rules) {
            if (rule.name() == null || rule.name().isBlank()) continue;
            out.computeIfAbsent(rule.name(), k -> new ArrayList<>()).add(rule);
        }
        return out;
    }
}
