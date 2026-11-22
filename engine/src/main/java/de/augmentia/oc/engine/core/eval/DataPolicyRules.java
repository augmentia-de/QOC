package de.augmentia.oc.engine.core.eval;

import de.augmentia.oc.engine.core.contract.permission.DataPolicy;
import de.augmentia.oc.engine.core.contract.permission.DataPolicyDecision;
import de.augmentia.oc.engine.core.contract.permission.DataPolicyEffect;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.model.SessionId;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Simple rule-based DataPolicy loaded from a JSON file.
 * Rules: [{ "tool": "shell", "resource": "*", "effect": "DENY", "reason": "..." }]
 * Default: ALLOW (pass-through) if no rule matches.
 */
public final class DataPolicyRules implements DataPolicy {

    private final List<Rule> rules;

    public DataPolicyRules(List<Rule> rules) {
        this.rules = rules == null ? List.of() : List.copyOf(rules);
    }

    public static DataPolicyRules load(Path file) {
        if (file == null || !Files.exists(file)) return new DataPolicyRules(List.of());
        try {
            String json = Files.readString(file);
            Object decoded = JsonValues.toJava(Json.parse(json).valueOrNull());
            List<Rule> rules = new ArrayList<>();
            if (decoded instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> raw) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) raw;
                        String tool = String.valueOf(m.getOrDefault("tool", "*"));
                        String resource = String.valueOf(m.getOrDefault("resource", "*"));
                        String effectStr = String.valueOf(m.getOrDefault("effect", "ALLOW"));
                        DataPolicyEffect effect = DataPolicyEffect.valueOf(effectStr.toUpperCase());
                        String reason = String.valueOf(m.getOrDefault("reason", ""));
                        rules.add(new Rule(tool, resource, effect, reason));
                    }
                }
            }
            return new DataPolicyRules(rules);
        } catch (IOException | RuntimeException e) {
            return new DataPolicyRules(List.of());
        }
    }

    @Override
    public DataPolicyDecision evaluate(SessionId sessionId, String agent, String tool,
                                      String resource, Object output) {
        for (Rule r : rules) {
            if (matches(r.tool, tool) && matches(r.resource, resource)) {
                if (r.effect == DataPolicyEffect.DENY) {
                    return DataPolicyDecision.deny(r.reason);
                }
                if (r.effect == DataPolicyEffect.FILTER) {
                    // For FILTER, return the output as-is (filtering logic is rule-specific)
                    // In a full implementation, r would specify which fields to remove
                    return DataPolicyDecision.filter(JsonValues.fromJava(output), r.reason);
                }
                return DataPolicyDecision.allow();
            }
        }
        return DataPolicyDecision.allow();
    }

    private static boolean matches(String pattern, String value) {
        if (pattern == null || pattern.isBlank() || "*".equals(pattern)) return true;
        if (value == null) return false;
        return value.equalsIgnoreCase(pattern) || value.matches(pattern.replace("*", ".*"));
    }

    public record Rule(String tool, String resource, DataPolicyEffect effect, String reason) {}
}