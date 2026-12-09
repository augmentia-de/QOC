package de.augmentia.qoc.team.adapter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.team.domain.TeamPack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Converts a manifest JSON document into the parsed {@link TeamPack}. */
final class PackJson {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Hard cap for one parsed manifest (the plan's 256 KB file limit). */
    static final int MAX_MANIFEST_BYTES = 256 * 1024;

    private PackJson() {
    }

    /** Parses a manifest. Unknown fields are kept in {@link TeamPack#raw()} for validation. */
    static TeamPack parse(byte[] bytes, String fallbackId) {
        if (bytes == null || bytes.length > MAX_MANIFEST_BYTES) {
            throw new IllegalArgumentException("pack manifest is larger than 256 KB");
        }
        try {
            Map<String, Object> raw = JSON.readValue(bytes, new TypeReference<Map<String, Object>>() {});
            return parse(raw, fallbackId);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("pack manifest is not valid JSON: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    static TeamPack parse(Map<String, Object> raw, String fallbackId) {
        String id = string(raw.get("id"), fallbackId);
        if (id == null || id.isBlank()) throw new IllegalArgumentException("pack manifest has no id");
        List<TeamPack.PackAgent> agents = new ArrayList<>();
        for (Map<String, Object> item : maps(raw.get("agents"))) {
            agents.add(new TeamPack.PackAgent(
                    string(item.get("slot"), null),
                    bool(item.get("lead")),
                    string(item.get("name"), null),
                    string(item.get("role"), ""),
                    string(item.get("persona"), ""),
                    string(item.get("soul"), ""),
                    string(item.get("model"), "auto")));
        }
        List<TeamPack.PackSkill> skills = new ArrayList<>();
        for (Map<String, Object> item : maps(raw.get("skills"))) {
            skills.add(new TeamPack.PackSkill(
                    string(item.get("owner"), ""),
                    string(item.get("name"), null),
                    string(item.get("description"), ""),
                    string(item.get("body"), "")));
        }
        List<TeamPack.PackRoutine> routines = new ArrayList<>();
        for (Map<String, Object> item : maps(raw.get("routines"))) {
            routines.add(new TeamPack.PackRoutine(
                    string(item.get("owner"), ""),
                    string(item.get("name"), ""),
                    string(item.get("cron"), ""),
                    string(item.get("prompt"), "")));
        }
        List<TeamPack.PackAsk> asks = new ArrayList<>();
        for (Map<String, Object> item : maps(raw.get("asks"))) {
            asks.add(new TeamPack.PackAsk(
                    string(item.get("id"), null),
                    string(item.get("label"), ""),
                    string(item.get("example"), "")));
        }
        List<String> prompts = new ArrayList<>();
        Object firstPrompts = raw.get("first_prompts");
        if (firstPrompts instanceof List<?> list) {
            for (Object item : list) prompts.add(String.valueOf(item));
        }
        return new TeamPack(
                string(raw.get("schema_version"), "1"),
                id,
                string(raw.get("version"), ""),
                string(raw.get("label"), id),
                string(raw.get("description"), ""),
                string(raw.get("instructions"), ""),
                agents, skills, routines, asks,
                string(raw.get("workspace_hint"), ""),
                prompts, raw);
    }

    private static String string(Object value, String fallback) {
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private static boolean bool(Object value) {
        return value instanceof Boolean b ? b : "true".equalsIgnoreCase(String.valueOf(value));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) out.add((Map<String, Object>) map);
        }
        return out;
    }
}
