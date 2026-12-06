package de.augmentia.oc.engine.runtime.tool.memory;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.Fact;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryToolSupportTest {

    @Test
    void validatesAndTrimsRequiredFields() {
        assertEquals("Quarkus", MemoryToolSupport.entity("  Quarkus  "));
        assertEquals("version", MemoryToolSupport.relation(" version "));
        assertEquals("3.40", MemoryToolSupport.value(" 3.40 "));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.entity(" "));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.relation(null));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.value("x".repeat(
                MemoryToolSupport.MAX_VALUE_LENGTH + 1)));
    }

    @Test
    void acceptsProvenanceAsStringOrArrayAndDeduplicates() {
        JsonValue single = JsonValue.of(Map.of(
                "provenance", JsonValue.of(" file:pom.xml#L21 ")));
        assertEquals(List.of("file:pom.xml#L21"), MemoryToolSupport.provenance(single));

        JsonValue array = JsonValue.of(Map.of(
                "provenance", JsonValue.of(List.of(
                        JsonValue.of("file:pom.xml#L21"),
                        JsonValue.of("file:pom.xml#L21"),
                        JsonValue.of("session:ses_1")))));
        assertEquals(List.of("file:pom.xml#L21", "session:ses_1"),
                MemoryToolSupport.provenance(array));

        JsonValue invalid = JsonValue.of(Map.of("provenance", JsonValue.of(42)));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.provenance(invalid));
    }

    @Test
    void validatesConfidenceTierAndLimit() {
        assertEquals(1.0, MemoryToolSupport.confidence(JsonValue.of(Map.of())));
        assertEquals(0.42, MemoryToolSupport.confidence(JsonValue.of(Map.of(
                "confidence", JsonValue.of(0.42)))));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.confidence(JsonValue.of(Map.of(
                "confidence", JsonValue.of(1.5)))));

        assertEquals(0, MemoryToolSupport.tier(JsonValue.of(Map.of())));
        assertEquals(2, MemoryToolSupport.tier(JsonValue.of(Map.of("tier", JsonValue.of(2)))));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.tier(JsonValue.of(Map.of(
                "tier", JsonValue.of(1.5)))));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.tier(JsonValue.of(Map.of(
                "tier", JsonValue.of(-1)))));

        assertEquals(20, MemoryToolSupport.limit(JsonValue.of(Map.of()), 20));
        assertEquals(5, MemoryToolSupport.limit(JsonValue.of(Map.of("limit", JsonValue.of(5))), 20));
        assertEquals(MemoryToolSupport.MAX_LIMIT, MemoryToolSupport.limit(
                JsonValue.of(Map.of("limit", JsonValue.of(500))), 20));
        assertThrows(IllegalArgumentException.class, () -> MemoryToolSupport.limit(
                JsonValue.of(Map.of("limit", JsonValue.of(1.5))), 20));
    }

    @Test
    void factIdIsStableAndUsesUtf8() {
        String first = MemoryToolSupport.factId("Quarkus", "version", "3.40");
        String second = MemoryToolSupport.factId("Quarkus", "version", "3.40");
        assertEquals(first, second);
        assertNotEquals(first, MemoryToolSupport.factId("Quarkus", "version", "3.41"));
        assertTrue(first.startsWith("fact_"));
    }

    @Test
    void rendersFactWithProvenanceAndValidity() {
        Fact fact = new Fact("fact_1", "Quarkus", "version", "3.40", Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2026-12-01T00:00:00Z"), Instant.MAX,
                List.of("file:pom.xml#L21"), 0.9, 1);
        String rendered = MemoryToolSupport.renderFact(fact);
        assertTrue(rendered.contains("fact_1"));
        assertTrue(rendered.contains("file:pom.xml#L21"));
        assertTrue(rendered.contains("confidence=0.90"));
        assertFalse(rendered.contains("validUntil"));
    }
}
