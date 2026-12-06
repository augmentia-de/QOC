package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic importer for manually curated Markdown files.
 *
 * <p>Supported line syntax: {@code - entity: relation = value}. Lines that do
 * not match are ignored. The importer never calls an LLM and is safe to run on
 * AGENTS.md/RULES.md-style documents.</p>
 */
public final class MemoryImporter {

    private static final Pattern FACT_LINE = Pattern.compile(
            "^\\s*[-*]\\s*([^:]+):\\s*([^=]+?)\\s*=\\s*(.+?)\\s*$");
    private static final int MAX_VALUE_LENGTH = 8_000;

    private MemoryImporter() {
    }

    public static int importFile(MemoryStore store, MemoryScope scope, Path file, int tier)
            throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        return importMarkdown(store, scope, text, file.toString(), tier);
    }

    public static int importMarkdown(MemoryStore store, MemoryScope scope, String markdown,
                                     String source, int tier) {
        List<Fact> facts = parse(markdown, scope, source, tier);
        for (Fact fact : facts) store.upsert(fact);
        MemoryConsolidator.consolidate(store, scope);
        return facts.size();
    }

    public static List<Fact> parse(String markdown, MemoryScope scope, String source, int tier) {
        if (markdown == null || markdown.isBlank()) return List.of();
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        List<Fact> result = new ArrayList<>();
        String[] lines = markdown.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = FACT_LINE.matcher(lines[i]);
            if (!matcher.matches()) continue;
            String entity = matcher.group(1).trim();
            String relation = matcher.group(2).trim();
            String value = matcher.group(3).trim();
            if (entity.isBlank() || relation.isBlank() || value.isBlank()) continue;
            if (value.length() > MAX_VALUE_LENGTH) value = value.substring(0, MAX_VALUE_LENGTH);
            String factId = "fact_" + UUID.nameUUIDFromBytes(
                    (effectiveScope.key() + "|" + entity + "|" + relation + "|" + value)
                            .getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
            List<String> provenance = source == null || source.isBlank()
                    ? List.of() : List.of(source + "#L" + (i + 1));
            Instant now = Instant.now();
            result.add(new Fact(factId, entity, relation, value, now, now, null,
                    provenance, 1.0, Math.max(0, tier), effectiveScope));
        }
        return List.copyOf(result);
    }
}
