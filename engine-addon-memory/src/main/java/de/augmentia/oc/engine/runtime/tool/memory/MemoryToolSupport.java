package de.augmentia.oc.engine.runtime.tool.memory;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.eval.PermissionRules;
import de.augmentia.oc.engine.runtime.tool.JsonArgs;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Shared validation and parsing for the memory tools.
 *
 * <p>The addon deliberately keeps this logic here instead of changing the
 * engine's {@code Fact} or {@code MemoryStore} types. That keeps the tool
 * contract backward compatible while still rejecting malformed facts before
 * they reach the store.</p>
 */
public final class MemoryToolSupport {

    public static final int MAX_ENTITY_LENGTH = 200;
    public static final int MAX_RELATION_LENGTH = 120;
    public static final int MAX_VALUE_LENGTH = 8_000;
    public static final int MAX_TEXT_LENGTH = 4_000;
    public static final int MAX_PROVENANCE_ENTRIES = 20;
    public static final int MAX_PROVENANCE_LENGTH = 500;
    public static final int MAX_LIMIT = 100;
    public static final double DEFAULT_CONFIDENCE = 1.0;
    public static final int DEFAULT_TIER = 0;

    private MemoryToolSupport() {
    }

    public static String entity(String raw) {
        return required(raw, "entity", MAX_ENTITY_LENGTH);
    }

    public static String relation(String raw) {
        return required(raw, "relation", MAX_RELATION_LENGTH);
    }

    public static String value(String raw) {
        return required(raw, "value", MAX_VALUE_LENGTH);
    }

    /** Optional filter value: blank becomes {@code null}, otherwise validated. */
    public static String optionalFilter(String raw, String field, int maxLength) {
        if (raw == null || raw.isBlank()) return null;
        return required(raw, field, maxLength);
    }

    public static List<String> provenance(JsonValue arguments) {
        JsonValue value = JsonArgs.field(arguments, "provenance");
        if (value instanceof JsonValue.Null) return List.of();
        if (value instanceof JsonValue.Str text) {
            return normalizeProvenance(List.of(text.value()));
        }
        if (value instanceof JsonValue.Arr array) {
            List<String> entries = new ArrayList<>();
            for (JsonValue item : array.values()) {
                if (!(item instanceof JsonValue.Str text)) {
                    throw new IllegalArgumentException("provenance entries must be strings");
                }
                entries.add(text.value());
            }
            return normalizeProvenance(entries);
        }
        throw new IllegalArgumentException("provenance must be a string or an array of strings");
    }

    public static List<String> tags(JsonValue arguments) {
        JsonValue value = JsonArgs.field(arguments, "tags");
        if (value instanceof JsonValue.Null) return List.of();
        List<String> raw;
        if (value instanceof JsonValue.Str text) {
            raw = List.of(text.value());
        } else if (value instanceof JsonValue.Arr array) {
            raw = new ArrayList<>();
            for (JsonValue item : array.values()) {
                if (!(item instanceof JsonValue.Str text)) {
                    throw new IllegalArgumentException("tags entries must be strings");
                }
                raw.add(text.value());
            }
        } else {
            throw new IllegalArgumentException("tags must be a string or an array of strings");
        }
        List<String> tags = new ArrayList<>();
        for (String entry : raw) {
            if (entry == null || entry.isBlank()) continue;
            String normalized = entry.trim().toLowerCase(java.util.Locale.ROOT);
            if (normalized.length() > 80) throw new IllegalArgumentException("tag is too long");
            if (!tags.contains(normalized)) tags.add(normalized);
            if (tags.size() > 20) throw new IllegalArgumentException("too many tags");
        }
        return List.copyOf(tags);
    }

    public static double confidence(JsonValue arguments) {
        JsonValue value = JsonArgs.field(arguments, "confidence");
        if (value instanceof JsonValue.Null) return DEFAULT_CONFIDENCE;
        if (!(value instanceof JsonValue.Num number)) {
            throw new IllegalArgumentException("confidence must be a number");
        }
        double confidence = number.value().doubleValue();
        if (Double.isNaN(confidence) || confidence < 0.0 || confidence > 1.0) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
        return confidence;
    }

    public static int tier(JsonValue arguments) {
        JsonValue value = JsonArgs.field(arguments, "tier");
        if (value instanceof JsonValue.Null) return DEFAULT_TIER;
        if (!(value instanceof JsonValue.Num number)) {
            throw new IllegalArgumentException("tier must be an integer");
        }
        BigDecimal raw = number.value();
        int tier = raw.intValue();
        if (raw.compareTo(BigDecimal.valueOf(tier)) != 0) {
            throw new IllegalArgumentException("tier must be an integer");
        }
        if (tier < 0) {
            throw new IllegalArgumentException("tier must not be negative");
        }
        return tier;
    }

    public static int limit(JsonValue arguments, int fallback) {
        int limit = fallback;
        JsonValue value = JsonArgs.field(arguments, "limit");
        if (value instanceof JsonValue.Num number) {
            int parsed = number.value().intValue();
            if (number.value().compareTo(BigDecimal.valueOf(parsed)) != 0) {
                throw new IllegalArgumentException("limit must be an integer");
            }
            limit = parsed;
        } else if (!(value instanceof JsonValue.Null)) {
            throw new IllegalArgumentException("limit must be an integer");
        }
        if (limit <= 0) limit = fallback;
        return Math.min(MAX_LIMIT, Math.max(1, limit));
    }

    public static boolean includeRetired(JsonValue arguments) {
        return JsonArgs.field(arguments, "includeRetired") instanceof JsonValue.Bool flag && flag.value();
    }

    /**
     * Keeps the original UUID-v3 id scheme so facts written by older versions
     * remain idempotent. The only change is an explicit UTF-8 charset instead
     * of the platform default.
     */
    public static String factId(String entity, String relation, Object value) {
        String canonical = entity + "|" + relation + "|" + String.valueOf(value);
        return "fact_" + UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
    }

    /**
     * Uses the specific read/write action when the effective rule set mentions
     * it; otherwise falls back to the legacy {@code memory} action so existing
     * agent policies keep working.
     */
    public static String permissionAction(ToolContext context, String specific) {
        if (context == null || context.permissions() == null) return "memory";
        for (Rule rule : context.permissions()) {
            if (PermissionRules.matches(rule, specific, "memory")) return specific;
        }
        return "memory";
    }

    /** Renders one fact compactly for the model, including its provenance. */
    public static String renderFact(Fact fact) {
        if (fact == null) return "";
        StringBuilder text = new StringBuilder();
        text.append("- [").append(fact.factId()).append("] ")
                .append(fact.entity()).append(" / ").append(fact.relation())
                .append(" = ").append(fact.value());
        text.append(" (validFrom=").append(fact.validFrom())
                .append(", confidence=").append(formatConfidence(fact.confidence()))
                .append(", tier=").append(fact.tier());
        if (fact.validTo() != null && !fact.validTo().equals(Instant.MAX)) {
            text.append(", validUntil=").append(fact.validTo());
        }
        if (!fact.provenance().isEmpty()) {
            text.append(", source=").append(String.join(",", fact.provenance()));
        }
        return text.append(")").toString();
    }

    private static List<String> normalizeProvenance(List<String> raw) {
        List<String> entries = new ArrayList<>();
        for (String value : raw) {
            if (value == null || value.isBlank()) continue;
            String trimmed = value.trim();
            if (trimmed.length() > MAX_PROVENANCE_LENGTH) {
                throw new IllegalArgumentException("provenance entry is too long");
            }
            if (!entries.contains(trimmed)) entries.add(trimmed);
            if (entries.size() > MAX_PROVENANCE_ENTRIES) {
                throw new IllegalArgumentException("too many provenance entries");
            }
        }
        return List.copyOf(entries);
    }

    private static String required(String raw, String field, int maxLength) {
        if (raw == null) throw new IllegalArgumentException("missing field: " + field);
        String value = raw.trim();
        if (value.isEmpty()) throw new IllegalArgumentException(field + " must not be blank");
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(field + " is too long (max " + maxLength + " characters)");
        }
        return value;
    }

    private static String formatConfidence(double confidence) {
        if (confidence == Math.rint(confidence)) return Long.toString((long) confidence);
        return String.format(java.util.Locale.ROOT, "%.2f", confidence);
    }
}
