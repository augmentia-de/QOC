package de.augmentia.oc.engine.runtime.skill;

import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Per-agent skill policy shared by chat agents and workflow agents.
 *
 * <p>The policy separates three concerns that used to be mixed in different
 * agent formats:</p>
 *
 * <ul>
 *   <li>{@link #fixed()} skills are always rendered into the prompt when the
 *       policy is active.</li>
 *   <li>{@link #allow()} and {@link #deny()} narrow which skills may be
 *       visible and loaded. Deny wins. {@link #permissionRules()} compiles
 *       them into the same permission rules used by the chat path.</li>
 *   <li>{@link #filter()} controls the optional BM25 selection for
 *       {@link Mode#TOP_K}.</li>
 * </ul>
 *
 * <p>{@link Mode#TOP_K} is a hybrid mode: fixed skills are always included and
 * the ranker adds dynamically selected skills. This makes fixed workflow
 * skills and optional dynamic retrieval composable.</p>
 */
public record AgentSkillPolicy(
        boolean enabled,
        Mode mode,
        List<String> fixed,
        List<String> allow,
        List<String> deny,
        int max,
        SkillFilterOptions filter
) {

    public enum Mode {
        /** No skill block at all; the skill tool can still load by ID. */
        NONE,
        /** Only the configured fixed skills. */
        FIXED,
        /** Fixed skills plus BM25-selected skills for the current query. */
        TOP_K,
        /** All permitted and listed skills. */
        ALL
    }

    public AgentSkillPolicy {
        if (mode == null) mode = Mode.TOP_K;
        fixed = normalize(fixed);
        allow = normalize(allow);
        deny = normalize(deny);
        if (max < 0) max = 0;
        if (filter == null) filter = SkillFilterOptions.defaults();
    }

    /** Map the legacy chat/string spelling to the canonical mode. */
    public static Mode modeFrom(String value) {
        if (value == null || value.isBlank()) return Mode.TOP_K;
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "none", "off", "disabled" -> Mode.NONE;
            case "fixed", "core", "only" -> Mode.FIXED;
            case "all" -> Mode.ALL;
            case "top-k", "topk", "top_k", "dynamic", "auto" -> Mode.TOP_K;
            default -> Mode.TOP_K;
        };
    }

    /** The inverse of {@link #modeFrom(String)} for JSON compatibility. */
    public String promptName() {
        return switch (mode) {
            case NONE -> "none";
            case FIXED -> "core";
            case TOP_K -> "top-k";
            case ALL -> "all";
        };
    }

    /**
     * Legacy workflow-agent form {@code "skills": ["a", "b"]}.
     *
     * <p>An empty list means "no explicit policy" and therefore keeps the
     * previous global behaviour. The legacy form only selected skills for the
     * prompt; it did not restrict loading, so {@code allow} stays empty.</p>
     */
    public static AgentSkillPolicy legacyFixed(List<String> ids) {
        if (ids == null || ids.isEmpty()) return null;
        return new AgentSkillPolicy(true, Mode.FIXED, ids, List.of(), List.of(), 0,
                SkillFilterOptions.defaults());
    }

    /** A policy that only renders the given fixed patterns. */
    public static AgentSkillPolicy fixed(List<String> ids) {
        return new AgentSkillPolicy(true, Mode.FIXED, ids, List.of(), List.of(), 0,
                SkillFilterOptions.defaults());
    }

    /** A hybrid policy with fixed skills plus BM25 selection. */
    public static AgentSkillPolicy topK(List<String> fixed, SkillFilterOptions filter, int max) {
        return new AgentSkillPolicy(true, Mode.TOP_K, fixed, List.of(), List.of(), max,
                filter == null ? SkillFilterOptions.defaults() : filter);
    }

    public static AgentSkillPolicy none() {
        return new AgentSkillPolicy(true, Mode.NONE, List.of(), List.of(), List.of(), 0,
                SkillFilterOptions.defaults());
    }

    /**
     * Compile the policy allow/deny lists into the same permission rules the
     * chat path uses. Callers append these rules after agent permissions so
     * the skill policy stays authoritative for the {@code skill} action.
     */
    public List<Rule> permissionRules() {
        if (!enabled) {
            return List.of(new Rule("skill", "*", Effect.DENY));
        }
        if (allow.isEmpty() && deny.isEmpty()) return List.of();
        List<Rule> rules = new ArrayList<>();
        if (!allow.isEmpty()) {
            rules.add(new Rule("skill", "*", Effect.DENY));
            for (String pattern : allow) {
                rules.add(new Rule("skill", pattern, Effect.ALLOW));
            }
        }
        for (String pattern : deny) {
            rules.add(new Rule("skill", pattern, Effect.DENY));
        }
        return List.copyOf(rules);
    }

    /** Build the selection consumed by the context builder. */
    public SkillSelection selection(String query) {
        if (!enabled) return SkillSelection.none();
        return switch (mode) {
            case NONE -> SkillSelection.none();
            case FIXED -> new SkillSelection(SkillSelection.Mode.CORE, fixed, "",
                    filter, max);
            case TOP_K -> new SkillSelection(SkillSelection.Mode.TOP_K, fixed,
                    query == null ? "" : query, filter, max);
            case ALL -> SkillSelection.all(max);
        };
    }

    private static List<String> normalize(List<String> values) {
        if (values == null || values.isEmpty()) return List.of();
        List<String> result = new ArrayList<>(values.size());
        for (String value : values) {
            if (value == null || value.isBlank()) continue;
            result.add(value.trim());
        }
        return List.copyOf(result);
    }
}
