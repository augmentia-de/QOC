package de.augmentia.qoc.workflowrunner.model;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy;
import de.augmentia.oc.engine.runtime.skill.SkillFilterOptions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Accepts both workflow-agent skill formats:
 *
 * <pre>
 * "skills": ["a", "b"]                       // legacy: fixed/core
 * "skills": { "mode": "top-k", ... }         // canonical policy
 * </pre>
 */
public final class AgentSkillPolicyDeserializer extends JsonDeserializer<AgentSkillPolicy> {

    @Override
    public AgentSkillPolicy deserialize(JsonParser parser, DeserializationContext context)
            throws IOException {
        JsonNode node = parser.getCodec().readTree(parser);
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        if (node.isArray()) {
            return AgentSkillPolicy.legacyFixed(strings(node));
        }
        if (!node.isObject()) return null;

        boolean enabled = !node.has("enabled") || node.path("enabled").asBoolean(true);
        String mode = text(node, "mode", text(node, "prompt", "top-k"));
        List<String> fixed = strings(node.get("fixed"));
        if (fixed.isEmpty()) fixed = strings(node.get("core"));
        List<String> allow = strings(node.get("allow"));
        List<String> deny = strings(node.get("deny"));
        int max = Math.max(0, node.path("max").asInt(0));
        SkillFilterOptions filter = filter(node.get("filter"));
        return new AgentSkillPolicy(enabled, AgentSkillPolicy.modeFrom(mode),
                fixed, allow, deny, max, filter);
    }

    private static SkillFilterOptions filter(JsonNode node) {
        if (node == null || !node.isObject()) return null;
        boolean enabled = !node.has("enabled") || node.path("enabled").asBoolean(true);
        String strategy = text(node, "strategy", "bm25");
        int topK = Math.max(1, node.path("topK").asInt(3));
        double minScore = node.has("minScore") ? node.path("minScore").asDouble(0.25) : 0.25;
        int thresholdCount = Math.max(0, node.path("thresholdCount").asInt(20));
        List<String> alwaysInclude = strings(node.get("alwaysInclude"));
        return new SkillFilterOptions(enabled, strategy, topK, minScore, thresholdCount, alwaysInclude);
    }

    private static String text(JsonNode node, String field, String fallback) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? fallback : value.asText(fallback);
    }

    private static List<String> strings(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (item != null && item.isTextual() && !item.asText().isBlank()) {
                values.add(item.asText());
            }
        }
        return List.copyOf(values);
    }
}
