package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.Fact;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks whether memory facts are stale based on their provenance (file:line).
 * A fact is considered stale if the referenced file no longer exists or the
 * line number is out of range. A fact is also stale if the referenced line
 * no longer contains the fact's value (best-effort heuristic).
 */
public final class MemoryStalenessChecker {

    private MemoryStalenessChecker() {}

    /**
     * Returns the list of facts that are considered stale.
     *
     * @param facts list of facts to check
     * @return list of stale facts
     */
    public static List<Fact> findStale(List<Fact> facts) {
        List<Fact> stale = new ArrayList<>();
        if (facts == null) return stale;
        for (Fact fact : facts) {
            if (isStale(fact)) {
                stale.add(fact);
            }
        }
        return List.copyOf(stale);
    }

    /**
     * Checks if a single fact is stale.
     */
    public static boolean isStale(Fact fact) {
        if (fact == null || fact.provenance() == null || fact.provenance().isEmpty()) {
            return false; // no provenance = cannot determine staleness
        }
        for (String prov : fact.provenance()) {
            if (isProvenanceStale(prov, fact)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isProvenanceStale(String provenance, Fact fact) {
        // Provenance format: "file:line" or "file"
        String[] parts = provenance.split(":", 2);
        String filePath = parts[0];
        Path file = Path.of(filePath);

        if (!Files.exists(file)) {
            return true; // file deleted
        }

        if (parts.length < 2) {
            return false; // no line number, cannot check
        }

        int lineNum;
        try {
            lineNum = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return false; // not a line number
        }

        try {
            List<String> lines = Files.readAllLines(file);
            if (lineNum < 1 || lineNum > lines.size()) {
                return true; // line out of range
            }
            String line = lines.get(lineNum - 1).trim();
            // Heuristic: if the line no longer contains the relation=value pair,
            // the fact is stale. Check for the combined pattern "relation = value"
            // to avoid false positives from partial matches (e.g., "other_value"
            // containing "value").
            String relation = fact.relation();
            String value = String.valueOf(fact.value());
            String expected = relation + " = " + value;
            if (!line.contains(expected)) {
                return true;
            }
        } catch (Exception e) {
            return false; // cannot read file, assume not stale
        }

        return false;
    }
}